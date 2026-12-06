package ar.edu.utn.frc.tup.p4.assessment.gap.infrastructure;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;

/** Raw SQL fixtures shared by the PostgreSQL gap tests. */
final class GapPostgresFixtures {

    private static final String GENESIS_HASH = "0".repeat(64);

    private GapPostgresFixtures() {
    }

    /**
     * Inserts an active session row.
     *
     * @param jdbcTemplate database access
     * @param lastSignalAt last signal of the app, or null when it never signalled
     * @param lastClientSeq highest accepted client seq
     * @return the new session id
     */
    static UUID insertSession(JdbcTemplate jdbcTemplate, Instant lastSignalAt, long lastClientSeq) {
        UUID sessionId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO assessment_sessions (
                    session_id, attempt_id, student_id, device_key_id, device_public_key, install_id,
                    app_version, os, token_expires_at, scopes, state, liveness,
                    created_at, version, last_client_seq, last_client_hash, last_server_hash, last_signal_at)
                VALUES (?, ?, 'student-1', 'fixture-key', 'key', ?, '1.0', 'test', ?, 'INGEST', 'ACTIVE',
                    'ONLINE', now(), 0, ?, ?, ?, ?)
                """, sessionId, UUID.randomUUID().toString(), UUID.randomUUID(),
                Timestamp.from(Instant.now().plusSeconds(3600)),
                lastClientSeq, GENESIS_HASH, GENESIS_HASH,
                lastSignalAt == null ? null : Timestamp.from(lastSignalAt));
        return sessionId;
    }

    /**
     * Inserts one CLIENT evidence event outside any batch.
     *
     * @param jdbcTemplate database access
     * @param sessionId owning session
     * @param seq client seq
     * @param prevHash previous event hash
     * @param hash event hash
     */
    static void insertClientEvent(JdbcTemplate jdbcTemplate, UUID sessionId, long seq, String prevHash,
            String hash) {
        jdbcTemplate.update("""
                INSERT INTO assessment_events (
                    event_id, session_id, stream, seq, client_ts, server_ts, event_type, type_version,
                    payload, payload_canonical, payload_hash, prev_hash, event_hash, source, confidence)
                VALUES (?, ?, 'CLIENT', ?, now(), now(), 'HEARTBEAT', 1, '{}'::jsonb, '{}', ?, ?, ?,
                    'AGENT', 'CLIENT_REPORTED')
                """, UUID.randomUUID(), sessionId, seq, GENESIS_HASH, prevHash, hash);
    }
}
