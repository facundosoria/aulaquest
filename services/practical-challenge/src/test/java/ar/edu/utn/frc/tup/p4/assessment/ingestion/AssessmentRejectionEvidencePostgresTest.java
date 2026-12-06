package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatch;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentStream;
import ar.edu.utn.frc.tup.p4.assessment.store.JdbcServerEventAppender;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * ING-013 on real PostgreSQL: a rejected batch leaves one BATCH_REJECTED event in the SERVER
 * stream, with the reason and batch data in the payload, no rejected content and no FK to the
 * (never stored) batch.
 */
@Testcontainers(disabledWithoutDocker = true)
class AssessmentRejectionEvidencePostgresTest {

    private static final String GENESIS_HASH = "0".repeat(64);

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(AssessmentRejectionEvidencePostgresTest.class);

    private static JdbcTemplate jdbc;
    private static TransactionTemplate transactionTemplate;
    private static JdbcAssessmentRejectionEvidenceAdapter adapter;

    @BeforeAll
    static void migratePostgres() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(dataSource);
        transactionTemplate = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        adapter = new JdbcAssessmentRejectionEvidenceAdapter(new JdbcServerEventAppender(jdbc),
                transactionTemplate,
                new RejectionEvidenceProperties(0));
    }

    @Test
    void appendsOneServerEventPerRejectionWithItsReasonAndNoRejectedContent() {
        UUID sessionId = pairedSession();
        UUID batchId = UUID.randomUUID();
        AssessmentBatch batch = new AssessmentBatch(batchId, sessionId, AssessmentStream.CLIENT, 1, 2,
                List.of(), null, GENESIS_HASH, "2026-10-06T12:00:00.000Z", "key", "a".repeat(64), "signature");
        AuthenticatedAssessmentSession session = new AuthenticatedAssessmentSession(sessionId, "key",
                "F23uIo1343BJobdLoxZnqqO0TMrJOiF1lpNjQCf4zqk=");

        adapter.record(session, batch, AssessmentIngestionFailure.CHAIN_BREAK);
        adapter.record(session, batch, AssessmentIngestionFailure.BATCH_TOO_LARGE);

        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT stream, seq, event_type, source, confidence, batch_id, prev_hash, event_hash, payload
                  FROM assessment_events
                 WHERE session_id = ?
                 ORDER BY seq
                """, sessionId);
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0)).containsEntry("stream", "SERVER")
                .containsEntry("seq", 1L)
                .containsEntry("event_type", "BATCH_REJECTED")
                .containsEntry("source", "INGESTION")
                .containsEntry("confidence", "ATTESTED");
        assertThat(rows.get(0).get("batch_id")).isNull();
        assertThat(((String) rows.get(0).get("prev_hash")).trim()).isEqualTo(GENESIS_HASH);
        assertThat(((String) rows.get(1).get("prev_hash")).trim())
                .isEqualTo(((String) rows.get(0).get("event_hash")).trim());
        assertThat(rows.get(0).get("payload").toString())
                .contains("\"reasonCode\": \"CHAIN_BREAK\"").contains(batchId.toString())
                .doesNotContain("signature");
        assertThat(rows.get(1).get("payload").toString()).contains("\"reasonCode\": \"TOO_LARGE\"");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM assessment_events WHERE session_id = ? AND stream = 'CLIENT'
                """, Integer.class, sessionId)).isZero();
    }

    @Test
    void neverRetainsAnInvalidOrOversizedBatchHash() {
        UUID sessionId = pairedSession();
        AuthenticatedAssessmentSession session = session(sessionId);

        adapter.record(session, batchWithHash(sessionId, "arbitrary-text-not-a-digest"),
                AssessmentIngestionFailure.MALFORMED);
        adapter.record(session, batchWithHash(sessionId, "a".repeat(500)),
                AssessmentIngestionFailure.MALFORMED);
        adapter.record(session, batchWithHash(sessionId, "b".repeat(64)),
                AssessmentIngestionFailure.MALFORMED);

        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT payload FROM assessment_events WHERE session_id = ? ORDER BY seq", sessionId);
        assertThat(rows.get(0).get("payload").toString())
                .contains("\"batchHashInvalid\": true").doesNotContain("arbitrary-text-not-a-digest");
        assertThat(rows.get(1).get("payload").toString())
                .contains("\"batchHashInvalid\": true").doesNotContain("a".repeat(64));
        assertThat(rows.get(2).get("payload").toString()).contains("\"batchHash\": \"" + "b".repeat(64) + "\"");
    }

    @Test
    void storesOnlyTheReasonCodeWhenTheBodyNeverParsed() {
        UUID sessionId = pairedSession();

        adapter.record(session(sessionId), null, AssessmentIngestionFailure.BATCH_TOO_LARGE);

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT payload FROM assessment_events WHERE session_id = ?", sessionId);
        assertThat(row.get("payload").toString())
                .contains("\"reasonCode\": \"TOO_LARGE\"")
                .doesNotContain("batchId").doesNotContain("firstSeq").doesNotContain("batchHash");
    }

    @Test
    void dropsAppendsAfterTheConfiguredCapAndCountsThem() {
        UUID sessionId = pairedSession();
        AuthenticatedAssessmentSession session = session(sessionId);
        AssessmentBatch batch = batchWithHash(sessionId, "c".repeat(64));
        JdbcAssessmentRejectionEvidenceAdapter capped = new JdbcAssessmentRejectionEvidenceAdapter(
                new JdbcServerEventAppender(jdbc), transactionTemplate, new RejectionEvidenceProperties(2));

        capped.record(session, batch, AssessmentIngestionFailure.MALFORMED);
        capped.record(session, batch, AssessmentIngestionFailure.MALFORMED);
        capped.record(session, batch, AssessmentIngestionFailure.MALFORMED);

        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM assessment_events WHERE session_id = ? AND stream = 'SERVER'
                """, Integer.class, sessionId)).isEqualTo(2);
        assertThat(capped.droppedRejections(sessionId)).isEqualTo(1);
        assertThat(adapter.droppedRejections(sessionId)).isZero();
    }

    private AuthenticatedAssessmentSession session(UUID sessionId) {
        return new AuthenticatedAssessmentSession(sessionId, "key-" + sessionId,
                "F23uIo1343BJobdLoxZnqqO0TMrJOiF1lpNjQCf4zqk=");
    }

    private AssessmentBatch batchWithHash(UUID sessionId, String batchHash) {
        return new AssessmentBatch(UUID.randomUUID(), sessionId, AssessmentStream.CLIENT, 1, 2,
                List.of(), null, GENESIS_HASH, "2026-10-06T12:00:00.000Z", "key-" + sessionId, batchHash,
                "signature");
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
