package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * PostgreSQL round trip of the session read model: V24 stores the canonical stack snapshot at
 * pairing and the evidence path reads it back for IMAGE_DIGEST_MISMATCH (TML-016).
 */
@Testcontainers(disabledWithoutDocker = true)
class EvidenceSessionReadRepositoryPostgresTest {

    private static final String GENESIS_HASH = "0".repeat(64);
    private static final String SNAPSHOT = "{\"schema_version\":1,\"toolchains\":[{\"image\":\"maven@sha256:"
            + "7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5\"}],\"services\":[]}";

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(EvidenceSessionReadRepositoryPostgresTest.class);

    private static JdbcTemplate jdbc;
    private static EvidenceSessionReadRepository repository;

    @BeforeAll
    static void migratePostgres() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(dataSource);
        repository = new EvidenceSessionReadRepository(jdbc);
    }

    @Test
    void readsTheStackSnapshotPersistedAtPairingAndNullForSessionsWithoutOne() {
        String attemptId = UUID.randomUUID().toString();
        UUID withSnapshot = UUID.randomUUID();
        UUID withoutSnapshot = UUID.randomUUID();
        insertSession(withSnapshot, attemptId, SNAPSHOT, Instant.parse("2026-10-05T10:00:00Z"));
        insertSession(withoutSnapshot, attemptId, null, Instant.parse("2026-10-05T10:01:00Z"));

        List<EvidenceSessionReadRepository.StoredSession> sessions = repository.findByAttempt(attemptId);

        assertEquals(2, sessions.size());
        assertEquals(withSnapshot, sessions.get(0).sessionId());
        assertEquals(SNAPSHOT, sessions.get(0).stackSnapshot());
        assertEquals(withoutSnapshot, sessions.get(1).sessionId());
        assertNull(sessions.get(1).stackSnapshot());
    }

    private void insertSession(UUID sessionId, String attemptId, String snapshot, Instant createdAt) {
        jdbc.update("""
                INSERT INTO assessment_sessions (
                    session_id, attempt_id, student_id, device_key_id, device_public_key, install_id,
                    app_version, os, token_expires_at, scopes, state, liveness,
                    created_at, version, last_client_seq, last_client_hash, last_server_hash, stack_snapshot)
                VALUES (?, ?, ?, ?, ?, ?, '1.0', 'test', ?, 'INGEST', 'ACTIVE', 'ONLINE',
                    ?, 0, 0, ?, ?, ?)
                """, sessionId, attemptId, "student-" + sessionId, "key-" + sessionId,
                "F23uIo1343BJobdLoxZnqqO0TMrJOiF1lpNjQCf4zqk=", UUID.randomUUID(),
                Timestamp.from(Instant.parse("2027-10-05T10:00:00Z")),
                Timestamp.from(createdAt), GENESIS_HASH, GENESIS_HASH, snapshot);
    }
}
