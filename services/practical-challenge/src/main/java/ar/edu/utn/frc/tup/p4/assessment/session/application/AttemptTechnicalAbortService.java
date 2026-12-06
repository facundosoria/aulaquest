package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptClosePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEndReason;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEventTypes;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AttemptAbortFenceEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PairingCodeStore;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AttemptAbortRequest;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AttemptAbortResponse;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import lombok.Getter;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Durable, idempotent technical abort of a practical attempt. It fences every
 * late write, revokes the session and the live pairing code and enqueues the
 * safe cleanup of the attempt-owned repository. It never touches academic
 * resources: the Motor owns the budget and any compensation.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class AttemptTechnicalAbortService {

    /** Wire state of an aborted activation. */
    public static final String STATE_ABORTED = "ABORTED";

    /** The repository preparation hit its two-minute technical limit. */
    public static final String PREPARATION_TIMEOUT = "PREPARATION_TIMEOUT";

    /** The provider failed definitively or exhausted its retries. */
    public static final String PROVIDER_TERMINAL_FAILURE = "PROVIDER_TERMINAL_FAILURE";

    /** The absolute availability deadline passed before activation. */
    public static final String ABSOLUTE_DEADLINE_BEFORE_ACTIVATION = "ABSOLUTE_DEADLINE_BEFORE_ACTIVATION";

    /** The activation was definitively refused. */
    public static final String ACTIVATION_REFUSED = "ACTIVATION_REFUSED";

    /** The activation identity did not match the attempt. */
    public static final String ACTIVATION_IDENTITY_MISMATCH = "ACTIVATION_IDENTITY_MISMATCH";

    /** No desktop paired the attempt before the existing technical wait lifetime ended. */
    public static final String DESKTOP_WAIT_LIFETIME_EXPIRED = "DESKTOP_WAIT_LIFETIME_EXPIRED";

    /** Reasons a caller may send to start a technical abort. */
    private static final Set<String> CALLER_REASONS = Set.of(PREPARATION_TIMEOUT, PROVIDER_TERMINAL_FAILURE,
            ABSOLUTE_DEADLINE_BEFORE_ACTIVATION, ACTIVATION_REFUSED, ACTIVATION_IDENTITY_MISMATCH);

    /**
     * Practical-owned reasons a caller may only echo back to confirm an abort
     * Practical already recorded with that same reason; they never start one.
     */
    private static final Set<String> PRACTICAL_OWNED_REASONS = Set.of(DESKTOP_WAIT_LIFETIME_EXPIRED);

    /** Largest accepted diagnostic detail. */
    private static final int MAX_DETAIL = 500;

    /** Attempts of the students. */
    private final AttemptJpaRepository attempts;

    /** Sessions. */
    private final SessionStore sessions;

    /** Pairing codes. */
    private final PairingCodeStore codes;

    /** Session events. */
    private final SessionEvents events;

    /** Close of the attempts, read to avoid aborting a closed attempt. */
    private final AttemptClosePort closes;

    /** Durable identity fence for an abort of an attempt that has no row yet. */
    private final AttemptIdentityFenceService identityFence;

    /** Server time source. */
    private final Clock clock;

    /** Organization guard, optional only in isolated unit tests. */
    private OrganizationAccess organizationAccess;

    /**
     * Creates the service.
     * @param attemptRepository attempts
     * @param sessionStore sessions
     * @param pairingCodeStore pairing codes
     * @param sessionEvents session events
     * @param closePort close of the attempts
     * @param fenceService durable identity fence of an absent attempt
     * @param timeSource server time source
     */
    public AttemptTechnicalAbortService(AttemptJpaRepository attemptRepository, SessionStore sessionStore,
            PairingCodeStore pairingCodeStore, SessionEvents sessionEvents, AttemptClosePort closePort,
            AttemptIdentityFenceService fenceService, Clock timeSource) {
        this.attempts = attemptRepository;
        this.sessions = sessionStore;
        this.codes = pairingCodeStore;
        this.events = sessionEvents;
        this.closes = closePort;
        this.identityFence = fenceService;
        this.clock = timeSource;
    }

    /**
     * Wires the organization ownership policy without changing direct service tests.
     * @param access organization ownership policy
     */
    @Autowired(required = false)
    public void setOrganizationAccess(OrganizationAccess access) {
        this.organizationAccess = access;
    }

    /**
     * Aborts an attempt technically, exactly once. An existing row keeps the
     * original lock order (attempt only). Only an absent row takes the shared
     * create/abort fence, then rechecks the attempt under that same lock before
     * acknowledging, so an in-flight create cannot become READY after the ACK.
     * A Practical-owned reason is accepted only as the echo of the abort
     * Practical already recorded with that reason, and answers the same
     * idempotent replay; on any other attempt it stays an invalid reason.
     * @param attemptId the attempt of the path
     * @param request the abort sent by the Motor
     * @return the terminal state and its durable cleanup acknowledgement
     * @throws AlreadyActivated when the attempt is already active and must be reconciled, never cancelled
     * @throws AttemptNotFoundException when the attempt does not exist and no service organization can fence it
     */
    public AttemptAbortResponse abort(String attemptId, AttemptAbortRequest request) {
        requireRequest(request);
        boolean callerReason = CALLER_REASONS.contains(request.reason());
        if (!callerReason && !PRACTICAL_OWNED_REASONS.contains(request.reason())) {
            throw invalidReason();
        }
        if (!Objects.equals(attemptId, request.attemptId())) {
            throw new InvalidAbort("attempt_id must match the path");
        }
        if (!callerReason) {
            AttemptAbortResponse echoed = identityFence.inTransaction(
                    () -> confirmOwnAbort(attemptId, request.reason()));
            if (echoed == null) {
                throw invalidReason();
            }
            return echoed;
        }
        AttemptAbortResponse existing = identityFence.inTransaction(() -> abortExisting(attemptId, request));
        if (existing != null) {
            return existing;
        }
        UUID organizationId = identityFence.callerOrganization().orElse(null);
        if (organizationId == null) {
            throw new AttemptNotFoundException(attemptId);
        }
        identityFence.ensureFence(organizationId, attemptId, AttemptAbortFenceEntity.ABORTED);
        return identityFence.inTransaction(() -> abortAbsentOrRaced(organizationId, attemptId, request));
    }

    private AttemptAbortResponse abortExisting(String attemptId, AttemptAbortRequest request) {
        AttemptEntity attempt = attempts.findByIdForUpdate(attemptId).orElse(null);
        if (attempt == null) {
            return null;
        }
        requireOrganization(attempt);
        return apply(attempt, request.abortKey(), request.reason(), request.detail());
    }

    /**
     * Confirms an abort Practical itself recorded with the echoed reason. It
     * never writes: a missing, healthy or otherwise aborted attempt yields null.
     * @param attemptId the attempt whose own abort is confirmed
     * @param reason the echoed technical abort reason
     * @return the confirmed abort response, or null when the attempt does not own that abort
     */
    private AttemptAbortResponse confirmOwnAbort(String attemptId, String reason) {
        AttemptEntity attempt = attempts.findByIdForUpdate(attemptId).orElse(null);
        if (attempt == null) {
            return null;
        }
        requireOrganization(attempt);
        if (!attempt.isTechnicallyAborted() || !reason.equals(attempt.getTechnicalAbortReason())) {
            return null;
        }
        return response(attempt, true, 0, 0);
    }

    private static InvalidAbort invalidReason() {
        return new InvalidAbort("reason must be one of " + CALLER_REASONS);
    }

    private AttemptAbortResponse abortAbsentOrRaced(UUID organizationId, String attemptId,
            AttemptAbortRequest request) {
        AttemptAbortFenceEntity fence = identityFence.lock(organizationId, attemptId);
        if (fence == null) {
            throw new AttemptNotFoundException(attemptId);
        }
        AttemptEntity raced = attempts.findByIdForUpdate(attemptId).orElse(null);
        if (raced != null) {
            requireOrganization(raced);
            return apply(raced, request.abortKey(), request.reason(), request.detail());
        }
        boolean alreadyAborted = fence.getAbortKey() != null;
        if (!alreadyAborted) {
            fence.recordAbort(request.abortKey(), request.reason(), bounded(request.detail()), clock.instant());
            identityFence.save(fence);
        }
        return fenceResponse(attemptId, fence, alreadyAborted);
    }

    private static AttemptAbortResponse fenceResponse(String attemptId, AttemptAbortFenceEntity fence,
            boolean alreadyAborted) {
        return new AttemptAbortResponse(attemptId, AttemptAbortResponse.ABORTED, fence.getAbortKey(),
                fence.getAbortedAt(), alreadyAborted, fence.getReason(), 0, 0,
                AttemptEntity.CLEANUP_NOT_REQUIRED, true, null);
    }

    /**
     * Applies a Practical-owned terminal abort (preparation timeout, provider
     * failure, absolute deadline or desktop wait lifetime) with a deterministic
     * idempotency key, so a repeated sweep cannot create a second abort.
     * @param attemptId the attempt
     * @param reason stable Practical-owned reason
     * @param detail bounded diagnostic detail
     * @return the terminal state, or empty when the attempt activated meanwhile
     */
    @Transactional
    public Optional<AttemptAbortResponse> abortExpired(String attemptId, String reason, String detail) {
        AttemptEntity attempt = attempts.findByIdForUpdate(attemptId).orElse(null);
        if (attempt == null || attempt.isActivated()) {
            return Optional.empty();
        }
        String key = UUID.nameUUIDFromBytes((attemptId + ":" + reason).getBytes(StandardCharsets.UTF_8))
                .toString();
        return Optional.of(apply(attempt, key, reason, detail));
    }

    private AttemptAbortResponse apply(AttemptEntity attempt, String abortKey, String reason, String detail) {
        Instant now = clock.instant();
        if (attempt.isActivated()) {
            throw new AlreadyActivated(attempt);
        }
        if (attempt.isTechnicallyAborted()) {
            return response(attempt, true, 0, 0);
        }
        String failureCode = attempt.getProvisioningErrorCode() == null
                || attempt.getProvisioningErrorCode().isBlank()
                        ? PracticalErrorCode.PRACTICAL_TECHNICAL_ABORT.code() : attempt.getProvisioningErrorCode();
        Instant notBefore = attempt.getProvisioningClaimedUntil() != null
                && attempt.getProvisioningClaimedUntil().isAfter(now) ? attempt.getProvisioningClaimedUntil() : now;
        attempt.recordTechnicalAbort(abortKey, reason, now, failureCode);
        attempt.enqueueCleanup(notBefore, null);
        int revokedSessions = revokeActiveSession(attempt.getId(), detail, now);
        int revokedCodes = codes.invalidateLive(attempt.getId(), now);
        attempts.saveAndFlush(attempt);
        return response(attempt, false, revokedSessions, revokedCodes);
    }

    private int revokeActiveSession(String attemptId, String detail, Instant now) {
        Optional<AssessmentSessionEntity> active = sessions.lockActive(attemptId);
        if (active.isEmpty()) {
            return 0;
        }
        AssessmentSessionEntity session = active.get();
        session.revoke(SessionEndReason.TECHNICAL_ABORT, null, bounded(detail), now);
        sessions.update(session);
        events.appendAfterCommit(session.getId(), SessionEventTypes.SESSION_REVOKED,
                Map.of("reason", SessionEndReason.TECHNICAL_ABORT.name()));
        return 1;
    }

    private static String bounded(String detail) {
        if (detail == null) {
            return null;
        }
        return detail.length() <= MAX_DETAIL ? detail : detail.substring(0, MAX_DETAIL);
    }

    private static AttemptAbortResponse response(AttemptEntity attempt, boolean alreadyAborted,
            int revokedSessions, int revokedCodes) {
        String state = attempt.getCleanupState();
        boolean confirmed = AttemptEntity.CLEANUP_CONFIRMED.equals(state)
                || AttemptEntity.CLEANUP_NOT_REQUIRED.equals(state);
        return new AttemptAbortResponse(attempt.getId(), AttemptAbortResponse.ABORTED,
                attempt.getTechnicalAbortKey(), attempt.getTechnicalAbortedAt(), alreadyAborted,
                attempt.getTechnicalAbortReason(), revokedSessions, revokedCodes, state, confirmed,
                attempt.getCleanupReason());
    }

    private static void requireRequest(AttemptAbortRequest request) {
        if (request == null || request.attemptId() == null || request.attemptId().isBlank()
                || request.abortKey() == null || request.abortKey().isBlank()
                || request.reason() == null || request.reason().isBlank()) {
            throw new InvalidAbort("attempt_id, abort_key and reason are required");
        }
    }

    private void requireOrganization(AttemptEntity attempt) {
        if (organizationAccess != null) {
            organizationAccess.requireAttempt(attempt);
        }
    }

    /** Refusal of an abort with an invalid request. */
    public static class InvalidAbort extends RuntimeException {

        /** Serial version identifier for the exception serialization. */
        private static final long serialVersionUID = 1L;

        /**
         * Creates the refusal.
         * @param message bounded human-readable detail
         */
        public InvalidAbort(String message) {
            super(message);
        }
    }

    /** Refusal of an abort because the attempt already activated: reconcile, never cancel. */
    @Getter
    public static class AlreadyActivated extends RuntimeException {

        /** Serial version identifier for the exception serialization. */
        private static final long serialVersionUID = 1L;

        /** Attempt that is already active. */
        private final AttemptEntity attempt;

        /**
         * Creates the refusal.
         * @param activeAttempt the active attempt
         */
        public AlreadyActivated(AttemptEntity activeAttempt) {
            super("The attempt is already activated");
            this.attempt = activeAttempt;
        }
    }
}
