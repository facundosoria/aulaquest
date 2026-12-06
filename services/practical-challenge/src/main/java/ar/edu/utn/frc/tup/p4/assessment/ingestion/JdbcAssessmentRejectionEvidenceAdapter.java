package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatch;
import ar.edu.utn.frc.tup.p4.assessment.store.JdbcServerEventAppender;

import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * PostgreSQL adapter of the BATCH_REJECTED evidence (CON-108, ING-013). The event goes to the
 * SERVER stream of the session (CON-003, an independent backend-sequenced chain), carries no
 * rejected payload content and references the rejected batch only inside its payload, never
 * through {@code batch_id} (the FK points at accepted batches).
 *
 * <p>ING-013 bounds the storage: the number of appends per session is capped by
 * {@code app.assessment.ingestion.rejection-evidence.max-per-session} (0 = OPEN, unlimited).
 * When the cap is reached the append is dropped under the session lock and counted in memory,
 * because the append-only store cannot update a counter in place.
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public class JdbcAssessmentRejectionEvidenceAdapter implements AssessmentRejectionEvidencePort {

    /** Logger of the dropped rejections. */
    private static final Logger LOG = LoggerFactory.getLogger(JdbcAssessmentRejectionEvidenceAdapter.class);

    /** Event type of a rejected batch. */
    private static final String BATCH_REJECTED = "BATCH_REJECTED";

    /** Source of the ingestion evidence (CON-108). */
    private static final String INGESTION = "INGESTION";

    /** Lowercase SHA-256 wire digest, the only batch hash worth retaining (ING-013). */
    private static final Pattern SHA256_PATTERN = Pattern.compile("^[0-9a-f]{64}$");

    /** Sessions tracked at most in the dropped counter; further ones share one bucket. */
    static final int MAX_TRACKED_SESSIONS = 10_000;

    /** Key of the bucket the sessions beyond the bound share. */
    static final UUID OVERFLOW_SESSION = new UUID(0L, 0L);

    /** Writer of the SERVER stream, shared with the other server-authored events. */
    private final JdbcServerEventAppender serverEvents;

    /** Transaction boundary over the existing application datasource. */
    private final TransactionTemplate transactionTemplate;

    /** Per-session cap of the rejection appends; 0 means OPEN (unlimited). */
    private final int maxPerSession;

    /** Rejections dropped after the cap, per session (in memory, the store is append-only). */
    private final Map<UUID, AtomicLong> dropped = new ConcurrentHashMap<>();

    /**
     * Creates the rejection evidence adapter.
     *
     * @param serverEventAppender writer of the SERVER stream
     * @param assessmentTransactionTemplate shared datasource transaction boundary
     * @param rejectionEvidenceProperties per-session cap of the rejection appends
     */
    public JdbcAssessmentRejectionEvidenceAdapter(JdbcServerEventAppender serverEventAppender,
            TransactionTemplate assessmentTransactionTemplate,
            RejectionEvidenceProperties rejectionEvidenceProperties) {
        this.serverEvents = serverEventAppender;
        this.transactionTemplate = assessmentTransactionTemplate;
        this.maxPerSession = rejectionEvidenceProperties.maxPerSession();
    }

    /**
     * Appends one BATCH_REJECTED event to the SERVER stream of the session. The class is not
     * designed for extension: this method is the whole contract of the port.
     *
     * @param session authenticated session the request was bound to
     * @param batch rejected batch, possibly malformed
     * @param failure stable rejection category
     */
    @Override
    public void record(AuthenticatedAssessmentSession session, AssessmentBatch batch,
            AssessmentIngestionFailure failure) {
        transactionTemplate.executeWithoutResult(status -> appendWithinTransaction(session, batch, failure));
    }

    /**
     * Gives how many rejections of a session were dropped after the cap.
     *
     * @param sessionId the session
     * @return the dropped rejections, 0 when none
     */
    public long droppedRejections(UUID sessionId) {
        AtomicLong counter = dropped.get(keyFor(sessionId));
        return counter == null ? 0L : counter.get();
    }

    private void appendWithinTransaction(AuthenticatedAssessmentSession session, AssessmentBatch batch,
            AssessmentIngestionFailure failure) {
        if (!serverEvents.lockSession(session.sessionId())) {
            throw new IllegalStateException("The session of the rejected batch is not stored");
        }
        if (capReached(session.sessionId())) {
            recordDrop(session.sessionId());
            return;
        }
        serverEvents.append(session.sessionId(), BATCH_REJECTED, INGESTION, rejectionPayload(batch, failure),
                Instant.now());
    }

    private boolean capReached(UUID sessionId) {
        return maxPerSession > 0 && serverEvents.countOfType(sessionId, BATCH_REJECTED) >= maxPerSession;
    }

    private void recordDrop(UUID sessionId) {
        long total = dropped.computeIfAbsent(keyFor(sessionId), key -> new AtomicLong()).incrementAndGet();
        LOG.warn("BATCH_REJECTED for session {} dropped: the per-session cap of {} was reached ({} dropped)",
                sessionId, maxPerSession, total);
    }

    private UUID keyFor(UUID sessionId) {
        return dropped.size() >= MAX_TRACKED_SESSIONS && !dropped.containsKey(sessionId)
                ? OVERFLOW_SESSION : sessionId;
    }

    private ObjectNode rejectionPayload(AssessmentBatch batch, AssessmentIngestionFailure failure) {
        ObjectNode payload = JsonNodeFactory.instance.objectNode();
        if (batch != null && batch.batchId() != null) {
            payload.put("batchId", batch.batchId().toString());
        }
        payload.put("reasonCode", AssessmentRejectionReason.of(failure).name());
        if (batch != null && batch.firstSeq() >= 1 && batch.lastSeq() >= batch.firstSeq()) {
            payload.put("firstSeq", batch.firstSeq());
            payload.put("lastSeq", batch.lastSeq());
        }
        if (batch != null && batch.batchHash() != null) {
            if (SHA256_PATTERN.matcher(batch.batchHash()).matches()) {
                payload.put("batchHash", batch.batchHash());
            } else {
                // ING-013 and CON-008: never retain content that is not the expected digest.
                payload.put("batchHashInvalid", true);
            }
        }
        return payload;
    }

}
