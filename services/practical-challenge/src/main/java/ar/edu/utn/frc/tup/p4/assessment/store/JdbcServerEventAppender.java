package ar.edu.utn.frc.tup.p4.assessment.store;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentEventHasher;
import ar.edu.utn.frc.tup.p4.assessment.contract.JcsCanonicalizer;
import ar.edu.utn.frc.tup.p4.assessment.ingestion.AssessmentBatchReceiptResponse;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/**
 * Appends server-authored events to the SERVER stream of a session (CON-003): an
 * independent, backend-sequenced chain where every event carries the hash of the one
 * before it. The session events and {@code BATCH_REJECTED} go through here, so they
 * number and chain the events the same way; the evidence erasure audit
 * ({@code EvidenceErasureRepository}) also appends to this stream with its own SQL. Every
 * writer locks the session row first, which keeps the sequence serialized.
 *
 * <p>The caller owns the transaction and must call {@link #lockSession(UUID)} first in
 * it: the lock on the session row is what serializes the sequence of the stream.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class JdbcServerEventAppender {

    /** Stream of the server-authored evidence. */
    static final String SERVER_STREAM = "SERVER";

    /** First payload schema version. */
    static final int TYPE_VERSION = 1;

    /** JDBC access through the application datasource. */
    private final JdbcTemplate jdbcTemplate;

    /**
     * Creates the appender.
     * @param assessmentJdbcTemplate JDBC operations of the application datasource
     */
    public JdbcServerEventAppender(JdbcTemplate assessmentJdbcTemplate) {
        this.jdbcTemplate = assessmentJdbcTemplate;
    }

    /**
     * Locks the row of a session for the rest of the current transaction.
     * @param sessionId the session
     * @return true when the session exists
     */
    public boolean lockSession(UUID sessionId) {
        List<String> found = jdbcTemplate.queryForList(
                "SELECT session_id FROM assessment_sessions WHERE session_id = ? FOR UPDATE",
                String.class, sessionId);
        return !found.isEmpty();
    }

    /**
     * Appends one event to the SERVER stream of a session, chained to the last one.
     * @param sessionId the session, already locked by the caller
     * @param type the event type, for example {@code SESSION_STARTED}
     * @param source the producer (CON-001 {@code source}), for example {@code SESSION_API}
     * @param payload the event payload; it never holds a secret
     * @param at when the server produced the event
     */
    public void append(UUID sessionId, String type, String source, ObjectNode payload, Instant at) {
        append(sessionId, type, TYPE_VERSION, source, payload, at);
    }

    /**
     * Appends one event of a given payload schema version to the SERVER stream of a session. The version is
     * part of the signed event, so a reader that recomputes the chain uses the stored {@code type_version}.
     * @param sessionId the session, already locked by the caller
     * @param type the event type
     * @param typeVersion the payload schema version, at least 1
     * @param source the producer (CON-001 {@code source})
     * @param payload the event payload; it never holds a secret
     * @param at when the server produced the event
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public void append(UUID sessionId, String type, int typeVersion, String source, ObjectNode payload,
            Instant at) {
        Instant serverTs = at.truncatedTo(ChronoUnit.MILLIS);
        long seq = nextServerSeq(sessionId);
        String prevHash = lastServerHash(sessionId);
        String payloadJson = new String(JcsCanonicalizer.canonicalize(payload), StandardCharsets.UTF_8);
        String payloadHash = AssessmentEventHasher.payloadHash(payload);
        String eventHash = eventHash(new EventKey(sessionId, seq, serverTs, type, typeVersion, source), payloadHash,
                prevHash);
        jdbcTemplate.update("""
                INSERT INTO assessment_events (
                    event_id, session_id, stream, seq, client_ts, server_ts, event_type,
                    type_version, payload, payload_canonical, payload_hash, prev_hash, event_hash,
                    source, confidence, batch_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?, ?, ?, 'ATTESTED', NULL)
                """, UUID.randomUUID(), sessionId, SERVER_STREAM, seq, Timestamp.from(serverTs),
                Timestamp.from(serverTs), type, typeVersion, payloadJson, payloadJson,
                payloadHash, prevHash, eventHash, source);
    }

    /**
     * Counts the events of one type in the SERVER stream of a session.
     * @param sessionId the session
     * @param type the event type
     * @return how many are stored
     */
    public long countOfType(UUID sessionId, String type) {
        Long stored = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                  FROM assessment_events
                 WHERE session_id = ? AND stream = 'SERVER' AND event_type = ?
                """, Long.class, sessionId, type);
        return stored == null ? 0L : stored;
    }

    private long nextServerSeq(UUID sessionId) {
        Long next = jdbcTemplate.queryForObject("""
                SELECT COALESCE(MAX(seq), 0) + 1
                  FROM assessment_events
                 WHERE session_id = ? AND stream = 'SERVER'
                """, Long.class, sessionId);
        return next == null ? 1L : next;
    }

    private String lastServerHash(UUID sessionId) {
        List<String> hashes = jdbcTemplate.queryForList("""
                SELECT event_hash
                  FROM assessment_events
                 WHERE session_id = ? AND stream = 'SERVER'
                 ORDER BY seq DESC LIMIT 1
                """, String.class, sessionId);
        return hashes.isEmpty() ? AssessmentEventHasher.genesisHash() : hashes.get(0).trim();
    }

    /**
     * Computes the hash of a server event over its signed members (CON-002).
     * @param sessionId the session
     * @param seq the sequence in the SERVER stream
     * @param serverTs when the server produced it, at millisecond precision
     * @param type the event type
     * @param payloadHash the hash of the canonical payload
     * @param prevHash the hash of the previous event of the stream
     * @param source the producer
     * @return the lowercase hex SHA-256 of the canonical event
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    static String eventHash(UUID sessionId, long seq, Instant serverTs, String type, String payloadHash,
            String prevHash, String source) {
        return eventHash(new EventKey(sessionId, seq, serverTs, type, TYPE_VERSION, source), payloadHash, prevHash);
    }

    /**
     * Identity of a server event inside its stream.
     *
     * @param sessionId the session
     * @param seq the sequence in the SERVER stream
     * @param serverTs when the server produced it, at millisecond precision
     * @param type the event type
     * @param typeVersion the payload schema version
     * @param source the producer
     */
    record EventKey(UUID sessionId, long seq, Instant serverTs, String type, int typeVersion, String source) {
    }

    /**
     * Computes the hash of a server event of a given payload version over its signed members (CON-002).
     * @param key identity of the event
     * @param payloadHash the hash of the canonical payload
     * @param prevHash the hash of the previous event of the stream
     * @return the lowercase hex SHA-256 of the canonical event
     */
    static String eventHash(EventKey key, String payloadHash, String prevHash) {
        UUID sessionId = key.sessionId();
        long seq = key.seq();
        Instant serverTs = key.serverTs();
        String type = key.type();
        int typeVersion = key.typeVersion();
        String source = key.source();
        ObjectNode event = JsonNodeFactory.instance.objectNode();
        event.put("sessionId", sessionId.toString());
        event.put("stream", SERVER_STREAM);
        event.put("seq", seq);
        event.put("clientTs", AssessmentBatchReceiptResponse.formatServerTimestamp(serverTs));
        event.put("type", type);
        event.put("typeVersion", typeVersion);
        event.put("payloadHash", payloadHash);
        event.put("prevHash", prevHash);
        event.put("source", source);
        return AssessmentEventHasher.sha256Canonical(event);
    }
}
