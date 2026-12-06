package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import java.time.Clock;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import io.micrometer.core.instrument.MeterRegistry;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatch;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatchVerifier;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentLimits;
import ar.edu.utn.frc.tup.p4.assessment.contract.BatchConsentGate;
import ar.edu.utn.frc.tup.p4.assessment.contract.BatchVerificationVerdict;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionLivenessService;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SourceRateLimitedException;
import ar.edu.utn.frc.tup.p4.assessment.observability.IngestionMetrics;

/**
 * Verifies session binding and batch cryptography before append, and records the
 * connection signal of an accepted batch (SES-008).
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AssessmentBatchIngestionService {

    /** Logger of the best-effort rejection evidence failures. */
    private static final Logger LOG = LoggerFactory.getLogger(AssessmentBatchIngestionService.class);

    /** Transactional append boundary. */
    private final AssessmentBatchAppendPort appendPort;

    /** Configured CON-204 size bounds. */
    private final AssessmentLimits limits;

    /** Per-session request limiter of the batch route. */
    private final IngestionRateLimiter rateLimiter;

    /** Best-effort BATCH_REJECTED evidence of ING-013. */
    private final AssessmentRejectionEvidencePort rejectionEvidence;

    /** Consent version of a batch whose events need no consent check. */
    private static final int NO_CONSENT_NEEDED = 1;

    /**
     * Gate of a service built without one: it refuses every batch that needs a consent check (the client events of
     * the AI phases), so a missing wiring fails closed instead of skipping the check.
     */
    static final BatchConsentGate FAIL_CLOSED = (sessionId, batch) -> {
        if (BatchConsentGate.requiredVersion(batch) > NO_CONSENT_NEEDED) {
            throw new IllegalArgumentException("No consent gate is wired; the batch needs consent version "
                    + BatchConsentGate.requiredVersion(batch));
        }
    };

    /** Consent check of the events of a batch; Spring always wires the real one (a required dependency). */
    private BatchConsentGate consentGate = FAIL_CLOSED;

    /** Connection state of the session, refreshed by every accepted batch (SES-008). */
    private final SessionLivenessService liveness;

    /** Time source of the liveness signal. */
    private final Clock clock;

    /** Encapsulated optional instrumentation. */
    private final IngestionMetrics metrics;

    /**
     * Creates the ingestion service.
     *
     * @param batchAppendPort transactional batch/event persistence boundary
     * @param ingestionProperties configured CON-204 limits
     * @param ingestionRateLimiter per-session request limiter
     * @param rejectionEvidencePort best-effort rejection evidence boundary
     * @param sessionLiveness connection state of the session
     * @param serverClock time source of the liveness signal
     */
    public AssessmentBatchIngestionService(AssessmentBatchAppendPort batchAppendPort,
            AssessmentIngestionProperties ingestionProperties, IngestionRateLimiter ingestionRateLimiter,
            AssessmentRejectionEvidencePort rejectionEvidencePort, SessionLivenessService sessionLiveness,
            Clock serverClock) {
        this(batchAppendPort, ingestionProperties, ingestionRateLimiter, rejectionEvidencePort,
                sessionLiveness, serverClock,
                new IngestionMetrics(new StaticListableBeanFactory().getBeanProvider(
                        MeterRegistry.class)));
    }

    /** Creates an instrumented ingestion service using the optional registry wrapper.
     * @param batchAppendPort append boundary
     * @param ingestionProperties size bounds
     * @param ingestionRateLimiter request limiter
     * @param rejectionEvidencePort rejection sink
     * @param sessionLiveness liveness signal
     * @param serverClock server clock
     * @param ingestionMetrics optional instrumentation
     */
    @Autowired
    public AssessmentBatchIngestionService(AssessmentBatchAppendPort batchAppendPort,
            AssessmentIngestionProperties ingestionProperties, IngestionRateLimiter ingestionRateLimiter,
            AssessmentRejectionEvidencePort rejectionEvidencePort, SessionLivenessService sessionLiveness,
            Clock serverClock, IngestionMetrics ingestionMetrics) {
        this.appendPort = batchAppendPort;
        this.limits = new AssessmentLimits(ingestionProperties.maxEvents(), ingestionProperties.maxEventBytes());
        this.rateLimiter = ingestionRateLimiter;
        this.rejectionEvidence = rejectionEvidencePort;
        this.liveness = sessionLiveness;
        this.clock = serverClock;
        this.metrics = ingestionMetrics;
    }

    /**
     * Verifies and appends a batch bound to the already-authenticated session. Only an
     * accepted batch records a connection signal, with the server clock; a rejected one
     * never does.
     *
     * @param session authenticated session and registered key
     * @param batch incoming client batch
     * @return durable receipt, including the original receipt on an exact retry
     */
    public AssessmentBatchReceipt ingest(AuthenticatedAssessmentSession session, AssessmentBatch batch) {
        long started = System.nanoTime();
        try {
            return ingestMeasured(session, batch);
        } finally {
            metrics.duration(System.nanoTime() - started);
        }
    }

    private AssessmentBatchReceipt ingestMeasured(AuthenticatedAssessmentSession session, AssessmentBatch batch) {
        AssessmentAppendResult result;
        try {
            Objects.requireNonNull(session, "authenticated session is required");
            Objects.requireNonNull(batch, "batch is required");
            rateLimiter.acquire(session.sessionId().toString());
            result = verifyAndAppend(session, batch);
        } catch (AssessmentIngestionException rejection) {
            metrics.rejected(rejection.category());
            recordRejection(session, batch, rejection);
            throw rejection;
        } catch (SourceRateLimitedException limited) {
            metrics.rateLimited();
            throw limited;
        } catch (RuntimeException failure) {
            metrics.failed();
            throw failure;
        }
        metrics.appended(result, batch);
        try {
            liveness.recordSignal(session.sessionId(), clock.instant());
        } catch (RuntimeException failure) {
            metrics.signalFailed();
            throw failure;
        }
        return result.receipt();
    }

    private AssessmentAppendResult verifyAndAppend(AuthenticatedAssessmentSession session, AssessmentBatch batch) {
        if (!session.sessionId().equals(batch.sessionId())) {
            throw new AssessmentIngestionException(AssessmentIngestionFailure.SESSION_MISMATCH);
        }
        if (!session.deviceKeyId().equals(batch.keyId())) {
            throw new AssessmentIngestionException(AssessmentIngestionFailure.DEVICE_KEY_MISMATCH);
        }

        BatchVerificationVerdict verdict;
        try {
            verdict = AssessmentBatchVerifier.verify(batch,
                    session.devicePublicKeyBase64(), limits);
        } catch (IllegalArgumentException invalidPairedKey) {
            throw new AssessmentIngestionException(AssessmentIngestionFailure.SIGNATURE_INVALID, invalidPairedKey);
        }
        switch (verdict) {
            case VALID -> { }
            case MALFORMED -> throw new AssessmentIngestionException(AssessmentIngestionFailure.MALFORMED);
            case BATCH_TOO_LARGE -> throw new AssessmentIngestionException(AssessmentIngestionFailure.BATCH_TOO_LARGE);
            case BATCH_HASH_INVALID -> throw new AssessmentIngestionException(
                    AssessmentIngestionFailure.BATCH_HASH_INVALID);
            case SIGNATURE_INVALID -> throw new AssessmentIngestionException(
                    AssessmentIngestionFailure.SIGNATURE_INVALID);
            default -> throw new IllegalStateException("Unexpected batch verification verdict: " + verdict);
        }
        try {
            consentGate.require(session.sessionId(), batch);
        } catch (IllegalArgumentException notCovered) {
            throw new AssessmentIngestionException(AssessmentIngestionFailure.MALFORMED, notCovered);
        }
        return appendPort.appendWithDisposition(session, batch);
    }

    /**
     * Wires the check of the consent the session accepted, so the client events of the AI phases only arrive under
     * consent version 5 or later. The injection is required: a context without a gate does not start. A service
     * built by hand without calling this keeps {@link #FAIL_CLOSED}.
     * @param gate the consent check, never null
     */
    @Autowired
    void setConsentGate(BatchConsentGate gate) {
        this.consentGate = Objects.requireNonNull(gate, "the batch consent gate is required");
    }

    private void recordRejection(AuthenticatedAssessmentSession session, AssessmentBatch batch,
            AssessmentIngestionException rejection) {
        try {
            rejectionEvidence.record(session, batch, rejection.category());
        } catch (RuntimeException evidenceFailure) {
            // Best effort (ING-013): an evidence failure never replaces the rejection response.
            LOG.warn("BATCH_REJECTED evidence could not be recorded for session {}: {}",
                    session.sessionId(), evidenceFailure.getMessage());
        }
    }
}
