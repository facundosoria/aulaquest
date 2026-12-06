package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.contract.AiEvidenceTypes;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis;
import ar.edu.utn.frc.tup.p4.assessment.store.JdbcServerEventAppender;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.time.Clock;
import java.util.UUID;

/**
 * Stores the {@code AGENT_EDIT_APPLIED} events the correlation derives: one per agent edit that an editor event
 * showed being applied, written to the SERVER stream of the session that recorded the tool call. The reads derive the
 * same facts from the tool calls and the editor events, so this only makes them part of the chain (and erasable); it
 * is idempotent, a second run adds nothing, and it never changes what the reads say.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AgentEditEventWriter {

    /** Producer of the derived events. */
    static final String SOURCE = "EVIDENCE_STORE";

    /** Classification and matching of the agent edits. */
    private final AgentEditCorrelationService correlation;

    /** Writer of the SERVER stream. */
    private final JdbcServerEventAppender serverEvents;

    /** Shared datasource JDBC access. */
    private final JdbcTemplate jdbc;

    /** Time source of the events. */
    private final Clock clock;

    /**
     * Creates the writer.
     * @param agentEditCorrelation classification and matching of the agent edits
     * @param jdbcServerEventAppender writer of the SERVER stream
     * @param evidenceJdbcTemplate shared datasource JDBC operations
     * @param timeSource time source of the events
     */
    public AgentEditEventWriter(AgentEditCorrelationService agentEditCorrelation,
            JdbcServerEventAppender jdbcServerEventAppender, JdbcTemplate evidenceJdbcTemplate, Clock timeSource) {
        this.correlation = agentEditCorrelation;
        this.serverEvents = jdbcServerEventAppender;
        this.jdbc = evidenceJdbcTemplate;
        this.clock = timeSource;
    }

    /**
     * Stores the applied agent edits of an attempt that are not stored yet.
     * @param attemptId the attempt
     * @return how many events were stored
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int materialize(String attemptId) {
        int stored = 0;
        for (AgentEditAnalysis.Match match : correlation.analyze(attemptId).matches()) {
            if (match.appliedEventId() == null || match.basis() == AgentEditAnalysis.Basis.NONE) {
                continue;
            }
            UUID session = match.call().sessionId();
            if (!serverEvents.lockSession(session) || alreadyStored(session, match)) {
                continue;
            }
            ObjectNode payload = JsonNodeFactory.instance.objectNode();
            payload.put("turnId", match.call().turnId());
            payload.put("toolCallId", match.call().toolCallId());
            payload.put("path", match.call().path());
            payload.put("patchSha256", match.call().patchSha256());
            if (match.matchedInsertionSeq() == null) {
                payload.putNull("matchedInsertionSeq");
            } else {
                payload.put("matchedInsertionSeq", match.matchedInsertionSeq());
            }
            serverEvents.append(session, AiEvidenceTypes.AGENT_EDIT_APPLIED, SOURCE, payload, clock.instant());
            stored++;
        }
        return stored;
    }

    private boolean alreadyStored(UUID session, AgentEditAnalysis.Match match) {
        Long count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM assessment_events
                 WHERE session_id = ? AND stream = 'SERVER' AND event_type = 'AGENT_EDIT_APPLIED'
                   AND payload ->> 'turnId' = ? AND payload ->> 'toolCallId' = ?
                """, Long.class, session, match.call().turnId(), match.call().toolCallId());
        return count != null && count > 0;
    }
}
