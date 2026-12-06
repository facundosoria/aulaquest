package ar.edu.utn.frc.tup.p4.assessment.gap.infrastructure;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import ar.edu.utn.frc.tup.p4.assessment.gap.domain.AssessmentGap;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapVerdictPort;
import ar.edu.utn.frc.tup.p4.assessment.store.JdbcServerEventAppender;

import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Appends {@code GAP_VERDICT} events (CON-108) to the SERVER stream of the session through the
 * evidence store appender, so they are numbered and chained like every other server event. The
 * caller owns the transaction and the lock of the session row (the batch append already holds it);
 * the appender is asked to lock it again, which is harmless inside the same transaction.
 *
 * <p>The payload is {@code {kind, from, to, status, reconciledByBatchId?, refersToEventId?}}. The
 * appender does not return the id it generated, so the earlier UNEXPLAINED verdict that a RECONCILED
 * one refers to is looked up by its kind, range and status.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class JdbcGapVerdictProjector implements GapVerdictPort {

    /** Event type of the verdicts. */
    private static final String GAP_VERDICT = "GAP_VERDICT";

    /** Producer of the verdicts (CON-108). */
    private static final String INGESTION = "INGESTION";

    /** Verdict status of a gap nobody explained. */
    private static final String UNEXPLAINED = "UNEXPLAINED";

    /** Verdict status of a gap whose range was recovered. */
    private static final String RECONCILED = "RECONCILED";

    /** JDBC access through the application datasource. */
    private final JdbcTemplate jdbcTemplate;

    /** Appender of the SERVER stream. */
    private final JdbcServerEventAppender serverEvents;

    /**
     * Creates the projector.
     *
     * @param gapJdbcTemplate shared datasource JDBC operations
     * @param serverEventAppender appender of the SERVER stream
     */
    public JdbcGapVerdictProjector(JdbcTemplate gapJdbcTemplate, JdbcServerEventAppender serverEventAppender) {
        this.jdbcTemplate = gapJdbcTemplate;
        this.serverEvents = serverEventAppender;
    }

    /** {@inheritDoc} */
    @Override
    public void projectUnexplained(AssessmentGap gap) {
        lock(gap);
        if (findVerdictIds(gap, UNEXPLAINED).isEmpty()) {
            appendUnexplained(gap);
        }
    }

    /** {@inheritDoc} */
    @Override
    public void projectReconciled(AssessmentGap gap, UUID reconciledByBatchId, Instant at) {
        lock(gap);
        if (!findVerdictIds(gap, RECONCILED).isEmpty()) {
            return;
        }
        if (findVerdictIds(gap, UNEXPLAINED).isEmpty()) {
            appendUnexplained(gap);
        }
        UUID earlier = findVerdictIds(gap, UNEXPLAINED).get(0);
        ObjectNode payload = payload(gap, RECONCILED);
        payload.put("reconciledByBatchId", reconciledByBatchId.toString());
        payload.put("refersToEventId", earlier.toString());
        serverEvents.append(gap.sessionId(), GAP_VERDICT, INGESTION, payload, at);
    }

    private void lock(AssessmentGap gap) {
        if (!serverEvents.lockSession(gap.sessionId())) {
            throw new IllegalStateException("Session " + gap.sessionId() + " not found for the gap verdict");
        }
    }

    private void appendUnexplained(AssessmentGap gap) {
        serverEvents.append(gap.sessionId(), GAP_VERDICT, INGESTION, payload(gap, UNEXPLAINED), gap.detectedAt());
    }

    private static ObjectNode payload(AssessmentGap gap, String status) {
        ObjectNode payload = JsonNodeFactory.instance.objectNode();
        payload.put("kind", gap.kind().name());
        payload.put("from", gap.seqRange().from());
        payload.put("to", gap.seqRange().to());
        payload.put("status", status);
        return payload;
    }

    private List<UUID> findVerdictIds(AssessmentGap gap, String status) {
        return jdbcTemplate.queryForList("""
                SELECT event_id FROM assessment_events
                WHERE session_id = ? AND stream = 'SERVER' AND event_type = 'GAP_VERDICT'
                  AND payload ->> 'kind' = ? AND payload ->> 'status' = ?
                  AND (payload ->> 'from')::bigint = ? AND (payload ->> 'to')::bigint = ?
                ORDER BY seq
                LIMIT 1
                """, UUID.class, gap.sessionId(), gap.kind().name(), status, gap.seqRange().from(),
                gap.seqRange().to());
    }
}
