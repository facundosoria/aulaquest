package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentEventHasher;
import ar.edu.utn.frc.tup.p4.assessment.store.JdbcServerEventAppender;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU-11 on real PostgreSQL: the session events land in the SERVER stream of their
 * session, numbered from one and chained, with source SESSION_API and no secret in
 * the payload.
 */
@Testcontainers(disabledWithoutDocker = true)
class JdbcSessionEventSinkPostgresTest {

    private static final String GENESIS_HASH = "0".repeat(64);

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(JdbcSessionEventSinkPostgresTest.class);

    private static JdbcTemplate jdbc;
    private static JdbcSessionEventSink sink;

    @BeforeAll
    static void migratePostgres() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(dataSource);
        sink = new JdbcSessionEventSink(new JdbcServerEventAppender(jdbc), new DataSourceTransactionManager(dataSource),
                Clock.fixed(Instant.parse("2026-10-07T12:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void theEventsOfASessionAreNumberedAndChainedInTheServerStream() {
        UUID sessionId = pairedSession();

        sink.append(sessionId, "SESSION_CONSENT_RECORDED", Map.of("consentVersion", "2", "textHash", "a".repeat(64)));
        sink.append(sessionId, "SESSION_STARTED", Map.of("attemptId", "attempt-1", "deviceChanged", false));
        sink.append(sessionId, "SESSION_REVOKED", Map.of("reason", "LOGOUT", "actorId", "student-1"));

        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT seq, event_type, source, confidence, payload_canonical, prev_hash, event_hash, batch_id
                  FROM assessment_events WHERE session_id = ? AND stream = 'SERVER' ORDER BY seq
                """, sessionId);
        assertThat(rows).extracting(row -> row.get("event_type"))
                .containsExactly("SESSION_CONSENT_RECORDED", "SESSION_STARTED", "SESSION_REVOKED");
        assertThat(rows).extracting(row -> ((Number) row.get("seq")).longValue()).containsExactly(1L, 2L, 3L);
        assertThat(rows).allSatisfy(row -> {
            assertThat(row).containsEntry("source", "SESSION_API").containsEntry("confidence", "ATTESTED");
            assertThat(row.get("batch_id")).isNull();
        });
        assertThat(String.valueOf(rows.get(0).get("prev_hash")).trim()).isEqualTo(AssessmentEventHasher.genesisHash());
        assertThat(String.valueOf(rows.get(1).get("prev_hash")).trim())
                .isEqualTo(String.valueOf(rows.get(0).get("event_hash")).trim());
        assertThat(String.valueOf(rows.get(2).get("payload_canonical")))
                .isEqualTo("{\"actorId\":\"student-1\",\"reason\":\"LOGOUT\"}");
    }

    @Test
    void anEventOfAnUnknownSessionIsRefused() {
        UUID unknown = UUID.randomUUID();

        assertThatThrownBy(() -> sink.append(unknown, "SESSION_STARTED", Map.of()))
                .isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM assessment_events WHERE session_id = ?",
                Long.class, unknown)).isZero();
    }

    private UUID pairedSession() {
        UUID sessionId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO assessment_sessions (
                    session_id, attempt_id, student_id, device_key_id, device_public_key, install_id,
                    app_version, os, token_expires_at, scopes, state, liveness,
                    created_at, version, last_client_seq, last_client_hash, last_server_hash)
                VALUES (?, ?, ?, ?, ?, ?, '1.0', 'test', ?, 'INGEST', 'ACTIVE', 'ONLINE',
                    now(), 0, 0, ?, ?)
                """, sessionId, UUID.randomUUID().toString(), "student-" + sessionId, "key-" + sessionId,
                "F23uIo1343BJobdLoxZnqqO0TMrJOiF1lpNjQCf4zqk=", UUID.randomUUID(),
                Timestamp.from(Instant.parse("2027-10-05T10:00:00Z")),
                GENESIS_HASH, GENESIS_HASH);
        return sessionId;
    }
}
