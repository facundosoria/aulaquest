package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.contract.AiEvidenceTypes;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentEventHasher;
import ar.edu.utn.frc.tup.p4.assessment.contract.JcsCanonicalizer;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceErasureException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceEventNotFoundException;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Locked SERVER append followed by a guarded payload replacement (EVS-004).
 */
@Repository
public class EvidenceErasureRepository {

    /** CON-004 canonical UTC milliseconds, shared by stored and hashed timestamps. */
    private static final DateTimeFormatter UTC_MILLIS = DateTimeFormatter
            .ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

    /** Only the content-bearing types frozen by CON-008. */
    private static final Set<String> ERASABLE_TYPES = Stream.concat(
            Set.of("FILE_CHANGED", "FILE_SNAPSHOT", "PTY_COMMAND", "PTY_OUTPUT", "EDITOR_PASTE").stream(),
            AiEvidenceTypes.ALL_AI_TYPES.stream()).collect(Collectors.toUnmodifiableSet());

    /**
     * Types whose {@code interactionKey} is the {@code Idempotency-Key}
     * of an assistant step: erasing one also redacts the answer that
     * {@code assistant_steps} keeps for the idempotent replay.
     */
    private static final Set<String> STEP_LINKED_TYPES = Set.of(AiEvidenceTypes.AI_REQUEST,
            AiEvidenceTypes.AI_RESPONSE);

    /** Status of an assistant step whose stored answer was erased. */
    private static final String ERASED_STEP = "ERASED";

    /** Shared datasource JDBC access. */
    private final JdbcTemplate jdbc;

    /** Shared datasource transaction boundary. */
    private final TransactionTemplate transactions;

    /**
     * Creates the storage command.
     * @param jdbcTemplate shared datasource
     * @param transactionTemplate shared transaction manager
     */
    public EvidenceErasureRepository(JdbcTemplate jdbcTemplate, TransactionTemplate transactionTemplate) {
        this.jdbc = jdbcTemplate;
        this.transactions = transactionTemplate;
    }

    /**
     * Appends the audit before clearing; a clearing failure commits only the audit.
     * @param attemptId owning attempt
     * @param eventId single target
     * @param actorId authenticated administrator
     * @param reason controlled reason code
     * @return audit event identifier
     */
    public UUID erase(UUID attemptId, UUID eventId, String actorId, String reason) {
        Outcome outcome = transactions.execute(status -> eraseLocked(attemptId, eventId, actorId, reason));
        if (!outcome.cleared()) {
            throw new EvidenceErasureException(EvidenceErasureException.Code.CLEARING_FAILED);
        }
        return outcome.auditId();
    }

    private Outcome eraseLocked(UUID attemptId, UUID eventId, String actorId, String reason) {
        List<UUID> sessions = jdbc.queryForList("""
                SELECT s.session_id FROM assessment_sessions s JOIN assessment_events e USING (session_id)
                WHERE s.attempt_id = ? AND e.event_id = ? FOR UPDATE OF s
                """, UUID.class, attemptId.toString(), eventId);
        if (sessions.isEmpty()) {
            throw new EvidenceEventNotFoundException(eventId.toString());
        }
        Target target = jdbc.queryForObject("""
                SELECT event_type, payload_hash, assessment_erasure_audit(e) IS NOT NULL AS erased,
                    payload ->> 'interactionKey' AS interaction_key
                FROM assessment_events e WHERE event_id = ? FOR UPDATE
                """, (rs, row) -> new Target(rs.getString("event_type"), rs.getString("payload_hash").trim(),
                        rs.getBoolean("erased"), rs.getString("interaction_key")), eventId);
        if (target.erased()) {
            throw new EvidenceErasureException(EvidenceErasureException.Code.ALREADY_ERASED);
        }
        if (!ERASABLE_TYPES.contains(target.type())) {
            throw new EvidenceErasureException(EvidenceErasureException.Code.NOT_ERASABLE);
        }
        UUID auditId = appendAudit(sessions.getFirst(), eventId, target.payloadHash(), actorId, reason);
        ObjectNode marker = JsonNodeFactory.instance.objectNode().put("erased", true)
                .put("erasureEventId", auditId.toString());
        String canonical = canonical(marker);
        // Raw JDBC savepoints also work with the shared JPA transaction manager.
        jdbc.execute("SAVEPOINT assessment_payload_erasure");
        boolean cleared;
        try {
            cleared = jdbc.update("""
                    UPDATE assessment_events SET payload = CAST(? AS jsonb), payload_canonical = ?
                    WHERE event_id = ?
                    """, canonical, canonical, eventId) == 1;
            if (cleared) {
                redactAssistantStep(sessions.getFirst(), target);
            }
        } catch (DataAccessException failure) {
            // Do not expose/log SQL exception text: the audit is the safe failure record.
            jdbc.execute("ROLLBACK TO SAVEPOINT assessment_payload_erasure");
            cleared = false;
        }
        jdbc.execute("RELEASE SAVEPOINT assessment_payload_erasure");
        return new Outcome(auditId, cleared);
    }

    // The assistant keeps the answer of a step for its idempotent replay.
    // Erasing the matching AI event removes that copy in the same
    // savepoint: the content goes from both places or from neither.
    private void redactAssistantStep(UUID sessionId, Target target) {
        if (!STEP_LINKED_TYPES.contains(target.type()) || target.interactionKey() == null) {
            return;
        }
        UUID key;
        try {
            key = UUID.fromString(target.interactionKey());
        } catch (IllegalArgumentException notAStep) {
            return;
        }
        jdbc.update("UPDATE assistant_steps SET response = NULL, status = ? WHERE session_id = ? "
                + "AND idempotency_key = ?", ERASED_STEP, sessionId, key);
    }

    private UUID appendAudit(UUID sessionId, UUID eventId, String payloadHash, String actorId, String reason) {
        UUID auditId = UUID.randomUUID();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        String timestamp = UTC_MILLIS.format(now);
        ObjectNode payload = JsonNodeFactory.instance.objectNode();
        payload.putArray("targetEventIds").add(eventId.toString());
        payload.putArray("targets").addObject().put("eventId", eventId.toString()).put("payloadHash", payloadHash);
        payload.put("actorId", actorId).put("reason", reason).put("erasedAt", timestamp);
        long seq = jdbc.queryForObject("""
                SELECT COALESCE(MAX(seq), 0) + 1 FROM assessment_events WHERE session_id = ? AND stream = 'SERVER'
                """, Long.class, sessionId);
        List<String> heads = jdbc.queryForList("""
                SELECT event_hash FROM assessment_events WHERE session_id = ? AND stream = 'SERVER'
                ORDER BY seq DESC LIMIT 1
                """, String.class, sessionId);
        String previous = heads.isEmpty() ? AssessmentEventHasher.genesisHash() : heads.getFirst().trim();
        String auditPayloadHash = AssessmentEventHasher.payloadHash(payload);
        ObjectNode envelope = JsonNodeFactory.instance.objectNode();
        envelope.put("sessionId", sessionId.toString()).put("stream", "SERVER").put("seq", seq)
                .put("clientTs", timestamp).put("type", "PAYLOAD_ERASED").put("typeVersion", 1)
                .put("payloadHash", auditPayloadHash).put("prevHash", previous).put("source", "EVIDENCE_STORE");
        jdbc.update("""
                INSERT INTO assessment_events (event_id, session_id, stream, seq, client_ts, server_ts,
                    event_type, type_version, payload, payload_canonical, payload_hash, prev_hash,
                    event_hash, source, confidence)
                VALUES (?, ?, 'SERVER', ?, ?, ?, 'PAYLOAD_ERASED', 1, CAST(? AS jsonb), ?, ?, ?, ?,
                    'EVIDENCE_STORE', 'ATTESTED')
                """, auditId, sessionId, seq, Timestamp.from(now), Timestamp.from(now), canonical(payload),
                canonical(payload), auditPayloadHash, previous, AssessmentEventHasher.sha256Canonical(envelope));
        return auditId;
    }

    private String canonical(ObjectNode value) {
        return new String(JcsCanonicalizer.canonicalize(value), StandardCharsets.UTF_8);
    }

    /**
     * Metadata-only lookup; sensitive content never leaves the database.
     * @param type original event type
     * @param payloadHash original content proof
     * @param erased whether the original content was already removed
     * @param interactionKey the {@code interactionKey} of an AI event, or null
     */
    private record Target(String type, String payloadHash, boolean erased, String interactionKey) {
    }

    /**
     * Result returned after commit so failure cannot roll back the required audit.
     * @param auditId appended audit identifier
     * @param cleared whether the marker replacement succeeded
     */
    private record Outcome(UUID auditId, boolean cleared) {
    }
}
