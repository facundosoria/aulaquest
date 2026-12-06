package ar.edu.utn.frc.tup.p4.assessment.gap.ingestion;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Testcontainers;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatch;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentEventSource;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentStream;
import ar.edu.utn.frc.tup.p4.assessment.contract.ClientEventEnvelope;
import ar.edu.utn.frc.tup.p4.assessment.contract.Ed25519PublicKeyEncoding;
import ar.edu.utn.frc.tup.p4.assessment.ingestion.AssessmentBatchIngestionService;
import ar.edu.utn.frc.tup.p4.assessment.ingestion.AssessmentIngestionException;
import ar.edu.utn.frc.tup.p4.assessment.ingestion.AssessmentIngestionFailure;
import ar.edu.utn.frc.tup.p4.assessment.ingestion.AuthenticatedAssessmentSession;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEventSink;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * End to end proof of the liveness wiring on real PostgreSQL: a batch accepted by the real
 * ingestion service, JDBC adapter and liveness service brings an OFFLINE session
 * back ONLINE and advances {@code last_signal_at}; a rejected batch leaves both untouched.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {"spring.jpa.hibernate.ddl-auto=validate", "spring.flyway.enabled=true",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
        "spring.sql.init.mode=never", "spring.jpa.show-sql=false",
        "spring.jpa.defer-datasource-initialization=false",
        "spring.datasource.driver-class-name=org.postgresql.Driver"})
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor", "PMD.TooManyStaticImports"})
final class BatchIngestionMarksSessionOnlinePostgresTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String GENESIS_HASH = "0".repeat(64);
    private static final String STATE_CHANGED = "SESSION_STATE_CHANGED";

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(BatchIngestionMarksSessionOnlinePostgresTest.class);

    @Autowired
    private AssessmentBatchIngestionService ingestion;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private SessionEventSink eventSink;

    private AssessmentBatch batch;
    private AuthenticatedAssessmentSession session;
    private Instant staleSignal;

    @DynamicPropertySource
    static void configuresDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @BeforeEach
    void insertOfflineSession() throws Exception {
        batch = readBatch();
        session = new AuthenticatedAssessmentSession(batch.sessionId(), "fixture-key",
                Ed25519PublicKeyEncoding.rawToSpkiBase64ForStoredRecordCompatibility(
                        "F23uIo1343BJobdLoxZnqqO0TMrJOiF1lpNjQCf4zqk="));
        staleSignal = Instant.now().minus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.MILLIS);
        jdbc.update("""
                INSERT INTO assessment_sessions (
                    session_id, attempt_id, student_id, device_key_id, device_public_key, install_id,
                    app_version, os, token_expires_at, scopes, state, liveness,
                    created_at, last_signal_at, version, last_client_seq, last_client_hash, last_server_hash)
                VALUES (?, ?, ?, ?, ?, ?, '1.0', 'test', ?, 'INGEST', 'ACTIVE', 'OFFLINE',
                    ?, ?, 0, 0, ?, ?)
                """, batch.sessionId(), "attempt-1", "student-1", "fixture-key",
                session.devicePublicKeyBase64(), UUID.randomUUID(),
                Timestamp.from(Instant.now().plusSeconds(3600)), Timestamp.from(staleSignal),
                Timestamp.from(staleSignal), GENESIS_HASH, GENESIS_HASH);
    }

    @AfterEach
    void resetEvidence() {
        jdbc.execute("TRUNCATE TABLE assessment_events, assessment_batches, assessment_sessions CASCADE");
    }

    @Test
    void anAcceptedBatchBringsAnOfflineSessionOnlineAndAdvancesTheLastSignal() {
        ingestion.ingest(session, batch);

        assertThat(liveness()).isEqualTo("ONLINE");
        assertThat(lastSignalAt()).isAfter(staleSignal);
        verify(eventSink).append(eq(batch.sessionId()), eq(STATE_CHANGED),
                eq(Map.of("from", "OFFLINE", "to", "ONLINE")));
    }

    @Test
    void aRejectedReplayLeavesTheSessionOfflineWithTheSameLastSignal() {
        // The chain already reached seq 1, so the validly signed fixture batch (first_seq 1) is a replay.
        jdbc.update("UPDATE assessment_sessions SET last_client_seq = 1 WHERE session_id = ?", batch.sessionId());

        assertThatThrownBy(() -> ingestion.ingest(session, batch))
                .isInstanceOfSatisfying(AssessmentIngestionException.class,
                        failure -> assertThat(failure.category()).isEqualTo(AssessmentIngestionFailure.REPLAY));

        assertThat(liveness()).isEqualTo("OFFLINE");
        assertThat(lastSignalAt()).isEqualTo(staleSignal);
        verifyNoInteractions(eventSink);
    }

    private String liveness() {
        return jdbc.queryForObject("SELECT liveness FROM assessment_sessions WHERE session_id = ?",
                String.class, batch.sessionId());
    }

    private Instant lastSignalAt() {
        return jdbc.queryForObject("SELECT last_signal_at FROM assessment_sessions WHERE session_id = ?",
                Timestamp.class, batch.sessionId()).toInstant();
    }

    private AssessmentBatch readBatch() throws Exception {
        JsonNode eventFixture = readFixture("/assessment-contract/client-event-v1.json");
        JsonNode eventInput = eventFixture.get("input");
        JsonNode eventExpected = eventFixture.get("expected");
        ClientEventEnvelope event = new ClientEventEnvelope(
                UUID.fromString(eventInput.get("eventId").asString()),
                UUID.fromString(eventInput.get("sessionId").asString()), AssessmentStream.CLIENT,
                eventInput.get("seq").longValue(), eventInput.get("clientTs").asString(),
                eventInput.get("type").asString(), eventInput.get("typeVersion").intValue(),
                eventInput.get("payload"), eventExpected.get("payloadHash").asString(),
                eventExpected.get("prevHash").asString(), eventExpected.get("eventHash").asString(),
                AssessmentEventSource.AGENT);
        JsonNode batchFixture = readFixture("/assessment-contract/assessment-batch-v1.json");
        JsonNode batchData = batchFixture.get("batch");
        JsonNode expected = batchFixture.get("expected");
        return new AssessmentBatch(UUID.fromString(batchData.get("batchId").asString()),
                UUID.fromString(batchData.get("sessionId").asString()), AssessmentStream.CLIENT,
                1, 1, List.of(event), null, batchData.get("prevReceiptHash").asString(),
                "2026-10-03T12:31:00.000Z", "fixture-key", expected.get("batchHash").asString(),
                expected.get("signatureBase64").asString());
    }

    private JsonNode readFixture(String resource) throws Exception {
        try (var stream = getClass().getResourceAsStream(resource)) {
            if (stream == null) {
                throw new IllegalStateException("Missing fixture " + resource);
            }
            return MAPPER.readTree(stream);
        }
    }
}
