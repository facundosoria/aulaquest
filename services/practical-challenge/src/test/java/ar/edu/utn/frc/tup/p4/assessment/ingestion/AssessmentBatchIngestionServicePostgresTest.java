package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatch;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatchVerifier;
import ar.edu.utn.frc.tup.p4.assessment.contract.BatchVerificationVerdict;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionLivenessService;
import ar.edu.utn.frc.tup.p4.assessment.store.JdbcServerEventAppender;
import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

/**
 * ING-004 and ING-005 through the real ingestion service and append adapter: a lost response plus a
 * resend appends once and returns the same receipt, and repetition/conflict is rejected without
 * duplicating evidence (HU #6317, tasks #6318, #6319, #6320).
 */
@Testcontainers(disabledWithoutDocker = true)
class AssessmentBatchIngestionServicePostgresTest {

    /** Per-session rate limit wide enough that the retry cadence is never the failure under test. */
    private static final AssessmentIngestionProperties.RateLimit RATE =
            new AssessmentIngestionProperties.RateLimit(1_000, Duration.ofMinutes(1));

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(AssessmentBatchIngestionServicePostgresTest.class);

    private static JdbcTemplate jdbc;
    private static AssessmentBatchIngestionService service;

    private DeviceKeyFixture key;
    private UUID sessionId;
    private AuthenticatedAssessmentSession session;

    @BeforeAll
    static void migratePostgres() {
        AssessmentIngestionPostgresSupport.Harness harness = AssessmentIngestionPostgresSupport.migrate(POSTGRES);
        jdbc = harness.jdbc();
        TransactionTemplate transactions = harness.transactions();
        AssessmentIngestionProperties properties =
                new AssessmentIngestionProperties(1_048_576L, 500, 262_144L, RATE);
        AssessmentBatchAppendPort appendPort =
                new JdbcAssessmentBatchAppendAdapter(jdbc, transactions, Duration.ofMinutes(10));
        AssessmentRejectionEvidencePort rejectionEvidence = new JdbcAssessmentRejectionEvidenceAdapter(
                new JdbcServerEventAppender(jdbc), transactions, new RejectionEvidenceProperties(0));
        service = new AssessmentBatchIngestionService(appendPort, properties,
                new IngestionRateLimiter(properties, Clock.systemUTC()), rejectionEvidence,
                mock(SessionLivenessService.class), Clock.systemUTC());
    }

    @BeforeEach
    void openPairedSession() {
        key = new DeviceKeyFixture();
        sessionId = AssessmentIngestionPostgresSupport.pairedSession(jdbc, key);
        session = new AuthenticatedAssessmentSession(sessionId, key.keyId(), key.spkiPublicKeyBase64());
    }

    @AfterEach
    void resetEvidence() {
        AssessmentIngestionPostgresSupport.truncateEvidence(jdbc);
    }

    @Test
    void aLostResponseAndResendAppendOnceAndReturnTheSameReceipt() {
        AssessmentBatch batch = AssessmentBatchFixtures.batch(key, sessionId, UUID.randomUUID(), 1, 2,
                AssessmentBatchFixtures.genesisHash(), AssessmentBatchFixtures.genesisHash());
        assertThat(AssessmentBatchVerifier.verify(batch, spki(key)))
                .isEqualTo(BatchVerificationVerdict.VALID);

        AssessmentBatchReceipt first = service.ingest(session, batch);
        AssessmentBatchReceipt afterLostResponse = service.ingest(session, batch);

        assertThat(afterLostResponse).isEqualTo(first);
        assertThat(batchRows()).isEqualTo(1);
        assertThat(clientEvents()).isEqualTo(2);
        assertThat(serverEvents()).isZero();
    }

    @Test
    void theSameBatchIdWithDifferentContentIsAnIdempotencyConflict() {
        UUID batchId = UUID.randomUUID();
        AssessmentBatch accepted = AssessmentBatchFixtures.batch(key, sessionId, batchId, 1, 2,
                AssessmentBatchFixtures.genesisHash(), AssessmentBatchFixtures.genesisHash());
        service.ingest(session, accepted);

        AssessmentBatch conflict = AssessmentBatchFixtures.batch(key, sessionId, batchId, 3, 4,
                AssessmentBatchFixtures.genesisHash(), AssessmentBatchFixtures.genesisHash());
        AssessmentIngestionException failure = assertThrows(AssessmentIngestionException.class,
                () -> service.ingest(session, conflict));

        assertThat(failure.category()).isEqualTo(AssessmentIngestionFailure.IDEMPOTENCY_CONFLICT);
        assertThat(batchRows()).isEqualTo(1);
        assertThat(clientEvents()).isEqualTo(2);
    }

    @Test
    void aReplayedRangeUnderAnotherBatchIdIsRejectedWithTheAcceptedPosition() {
        AssessmentBatch first = AssessmentBatchFixtures.batch(key, sessionId, UUID.randomUUID(), 1, 2,
                AssessmentBatchFixtures.genesisHash(), AssessmentBatchFixtures.genesisHash());
        service.ingest(session, first);

        AssessmentBatch replay = AssessmentBatchFixtures.batch(key, sessionId, UUID.randomUUID(), 1, 2,
                AssessmentBatchFixtures.genesisHash(), AssessmentBatchFixtures.genesisHash());
        AssessmentIngestionException failure = assertThrows(AssessmentIngestionException.class,
                () -> service.ingest(session, replay));

        assertThat(failure.category()).isEqualTo(AssessmentIngestionFailure.REPLAY);
        assertThat(failure.lastAcceptedSeq()).isEqualTo(2L);
        assertThat(failure.lastAcceptedHash()).isEqualTo(first.events().get(1).hash());
        assertThat(batchRows()).isEqualTo(1);
        assertThat(clientEvents()).isEqualTo(2);
    }

    @Test
    void reusingAnEventIdInAnotherSessionIsAnEventIdConflict() {
        DeviceKeyFixture sharedKey = new DeviceKeyFixture();
        UUID firstSessionId = AssessmentIngestionPostgresSupport.pairedSession(jdbc, sharedKey);
        UUID secondSessionId = AssessmentIngestionPostgresSupport.pairedSession(jdbc, sharedKey);
        AuthenticatedAssessmentSession first =
                new AuthenticatedAssessmentSession(firstSessionId, sharedKey.keyId(), sharedKey.spkiPublicKeyBase64());
        AuthenticatedAssessmentSession second =
                new AuthenticatedAssessmentSession(secondSessionId, sharedKey.keyId(), sharedKey.spkiPublicKeyBase64());
        UUID sharedEventId = UUID.randomUUID();

        AssessmentBatch accepted = AssessmentBatchFixtures.batch(sharedKey, firstSessionId, UUID.randomUUID(),
                1, 1, AssessmentBatchFixtures.genesisHash(), AssessmentBatchFixtures.genesisHash(), sharedEventId);
        service.ingest(first, accepted);

        AssessmentBatch conflicting = AssessmentBatchFixtures.batch(sharedKey, secondSessionId, UUID.randomUUID(),
                1, 1, AssessmentBatchFixtures.genesisHash(), AssessmentBatchFixtures.genesisHash(), sharedEventId);
        AssessmentIngestionException failure = assertThrows(AssessmentIngestionException.class,
                () -> service.ingest(second, conflicting));

        assertThat(failure.category()).isEqualTo(AssessmentIngestionFailure.EVENT_ID_CONFLICT);
        assertThat(eventsOf(secondSessionId, "CLIENT")).isZero();
        assertThat(batchRowsOf(secondSessionId)).isZero();
    }

    @Test
    void aRejectedBatchLeavesServerEvidenceWithItsReasonCode() {
        UUID batchId = UUID.randomUUID();
        service.ingest(session, AssessmentBatchFixtures.batch(key, sessionId, batchId, 1, 2,
                AssessmentBatchFixtures.genesisHash(), AssessmentBatchFixtures.genesisHash()));

        AssessmentBatch conflict = AssessmentBatchFixtures.batch(key, sessionId, batchId, 3, 4,
                AssessmentBatchFixtures.genesisHash(), AssessmentBatchFixtures.genesisHash());
        assertThrows(AssessmentIngestionException.class, () -> service.ingest(session, conflict));

        assertThat(serverEvents()).isEqualTo(1);
        var payload = jdbc.queryForObject(
                "SELECT payload FROM assessment_events WHERE session_id = ? AND stream = 'SERVER'",
                String.class, sessionId);
        assertThat(payload).contains("IDEMPOTENCY_CONFLICT").contains(batchId.toString());
    }

    private String spki(DeviceKeyFixture deviceKey) {
        return deviceKey.spkiPublicKeyBase64();
    }

    private int batchRows() {
        return batchRowsOf(sessionId);
    }

    private int batchRowsOf(UUID id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM assessment_batches WHERE session_id = ?",
                Integer.class, id);
    }

    private int clientEvents() {
        return eventsOf(sessionId, "CLIENT");
    }

    private int serverEvents() {
        return eventsOf(sessionId, "SERVER");
    }

    private int eventsOf(UUID id, String stream) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM assessment_events WHERE session_id = ? AND stream = ?",
                Integer.class, id, stream);
    }
}
