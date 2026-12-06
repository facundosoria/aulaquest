package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatch;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentEventSource;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentStream;
import ar.edu.utn.frc.tup.p4.assessment.contract.ClientEventEnvelope;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs the evidence gate against the real SQL join on PostgreSQL: a session whose attempt
 * is still PROVISIONING, or FAILED, is refused with {@code WORKSPACE_NOT_READY} by the
 * actual {@code JdbcAssessmentBatchAppendAdapter}, and a READY or legacy attempt is not.
 * It replaces a check of the static decision method alone, which never executed the join.
 * Skipped when Docker is not available, like the other PostgreSQL tests.
 */
@Testcontainers(disabledWithoutDocker = true)
@SuppressWarnings("PMD.CommentSize")
class JdbcAssessmentBatchAppendAdapterWorkspaceGatePostgresTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final String FIXTURE_KEY_ID = "fixture-key";

    private static final String FIXTURE_PUBLIC_KEY = "F23uIo1343BJobdLoxZnqqO0TMrJOiF1lpNjQCf4zqk=";

    private static final String GENESIS_HASH = "0".repeat(64);

    private static final UUID TEST_ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");
    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(JdbcAssessmentBatchAppendAdapterWorkspaceGatePostgresTest.class);

    private static JdbcTemplate jdbc;

    private static TransactionTemplate transactions;

    private JdbcAssessmentBatchAppendAdapter adapter;

    private AssessmentBatch batch;

    private AuthenticatedAssessmentSession session;

    @BeforeAll
    static void migratePostgres() {
        AssessmentIngestionPostgresSupport.Harness harness = AssessmentIngestionPostgresSupport.migrate(POSTGRES);
        jdbc = harness.jdbc();
        transactions = harness.transactions();
    }

    @BeforeEach
    void readTheFixture() throws Exception {
        adapter = new JdbcAssessmentBatchAppendAdapter(jdbc, transactions, Duration.ofMinutes(10));
        batch = readBatch();
        session = new AuthenticatedAssessmentSession(batch.sessionId(), FIXTURE_KEY_ID, FIXTURE_PUBLIC_KEY);
    }

    @AfterEach
    void resetEvidence() {
        AssessmentIngestionPostgresSupport.truncateEvidence(jdbc);
    }

    @Test
    void refusesEvidenceWhileTheAttemptWorkspaceIsProvisioning() {
        String attempt = attempt("PROVISIONING", null);
        insertSession(attempt);

        assertThatThrownBy(() -> adapter.appendWithDisposition(session, batch))
                .isInstanceOfSatisfying(AssessmentIngestionException.class,
                        failure -> assertThat(failure.category())
                                .isEqualTo(AssessmentIngestionFailure.WORKSPACE_NOT_READY));
        assertThat(count("assessment_batches")).isZero();
        assertThat(count("assessment_events")).isZero();
    }

    @Test
    void refusesEvidenceWhenTheAttemptWorkspaceFailed() {
        String attempt = attempt("FAILED", null);
        insertSession(attempt);

        assertThatThrownBy(() -> adapter.appendWithDisposition(session, batch))
                .isInstanceOfSatisfying(AssessmentIngestionException.class,
                        failure -> assertThat(failure.category())
                                .isEqualTo(AssessmentIngestionFailure.WORKSPACE_NOT_READY));
    }

    @Test
    void acceptsEvidenceOnceTheWorkspaceIsReady() {
        String attempt = attempt("PROVISIONING", null);
        insertSession(attempt);
        assertThatThrownBy(() -> adapter.appendWithDisposition(session, batch))
                .isInstanceOf(AssessmentIngestionException.class);

        jdbc.update("UPDATE attempts SET provisioning_status = 'READY', repository_url = 'https://example.invalid/r' "
                + "WHERE attempt_id = ?", attempt);

        assertThat(adapter.appendWithDisposition(session, batch).inserted()).isTrue();
        assertThat(count("assessment_batches")).isEqualTo(1);
    }

    @Test
    void aSessionWithoutAnAttemptRowIsLeftToTheOtherGates() {
        insertSession(UUID.randomUUID().toString());

        assertThatCode(() -> adapter.ensureWorkspaceReady(batch.sessionId())).doesNotThrowAnyException();
    }

    private String attempt(String provisioningStatus, String repositoryUrl) {
        String language = UUID.randomUUID().toString();
        String profile = UUID.randomUUID().toString();
        String type = UUID.randomUUID().toString();
        String challenge = UUID.randomUUID().toString();
        String attempt = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO languages (language_id,name) VALUES (?, ?)", language, language.substring(0, 20));
        jdbc.update("INSERT INTO profiles (profile_id,name,language_id,version,is_active) VALUES (?, 'test', ?, 1, true)",
                profile, language);
        jdbc.update("INSERT INTO challenge_types (challenge_type_id,profile_id,modification_datetime,version,"
                + "is_active,allow_multifile) VALUES (?, ?, now(), 1, true, false)", type, profile);
        jdbc.update("INSERT INTO practical_challenges (practical_challenge_id,challenge_type_id,statement,"
                + "repository_url,version_commit_sha,creation_datetime,version,organization_id) "
                + "VALUES (?, ?, 'test', 'https://example.invalid', 'sha', now(), 1, ?)", challenge, type,
                TEST_ORGANIZATION_ID);
        jdbc.update("INSERT INTO attempts (attempt_id,practical_challenge_id,repository_url,creation_datetime,"
                + "provisioning_status,organization_id) VALUES (?, ?, ?, now(), ?, ?)", attempt, challenge,
                repositoryUrl, provisioningStatus, TEST_ORGANIZATION_ID);
        return attempt;
    }

    private void insertSession(String attemptId) {
        jdbc.update("""
                INSERT INTO assessment_sessions (
                    session_id, attempt_id, student_id, device_key_id, device_public_key, install_id,
                    app_version, os, token_expires_at, scopes, state, liveness,
                    created_at, version, last_client_seq, last_client_hash, last_server_hash)
                VALUES (?, ?, ?, ?, ?, ?, '1.0', 'test', ?, 'INGEST', 'ACTIVE', 'ONLINE',
                    now(), 0, 0, ?, ?)
                """, batch.sessionId(), attemptId, "student-" + batch.sessionId(), FIXTURE_KEY_ID,
                FIXTURE_PUBLIC_KEY, UUID.randomUUID(), Timestamp.from(Instant.now().plusSeconds(3600)),
                GENESIS_HASH, GENESIS_HASH);
    }

    private static long count(String table) {
        Long count = jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
        return count == null ? 0 : count;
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
                "2026-10-03T12:31:00.000Z", FIXTURE_KEY_ID, expected.get("batchHash").asString(),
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
