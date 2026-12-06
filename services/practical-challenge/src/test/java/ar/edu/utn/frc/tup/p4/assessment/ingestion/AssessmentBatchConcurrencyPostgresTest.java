package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatch;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionLivenessService;
import ar.edu.utn.frc.tup.p4.assessment.store.JdbcServerEventAppender;
import ar.edu.utn.frc.tup.p4.support.Concurrently;
import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * ING-015 on real PostgreSQL: concurrent batches of one session are serialized, so a duplicate
 * delivery appends exactly once and consecutive ranges never interleave or break the chain
 * (HU #6317, task #6541).
 */
@Testcontainers(disabledWithoutDocker = true)
class AssessmentBatchConcurrencyPostgresTest {

    /** Iterations per scenario, to surface rare interleavings. */
    private static final int ITERATIONS = 5;

    /** Callers of the duplicate-delivery scenario. */
    private static final int DUPLICATE_CALLERS = 4;

    /** Per-session rate limit wide enough that concurrency is the only variable under test. */
    private static final AssessmentIngestionProperties.RateLimit RATE =
            new AssessmentIngestionProperties.RateLimit(1_000, Duration.ofMinutes(1));

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(AssessmentBatchConcurrencyPostgresTest.class);

    private static JdbcTemplate jdbc;
    private static AssessmentBatchIngestionService service;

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

    @AfterEach
    void resetEvidence() {
        AssessmentIngestionPostgresSupport.truncateEvidence(jdbc);
    }

    @Test
    void concurrentDeliveriesOfTheSameBatchAppendExactlyOnce() throws Exception {
        for (int iteration = 0; iteration < ITERATIONS; iteration++) {
            DeviceKeyFixture key = new DeviceKeyFixture();
            UUID sessionId = AssessmentIngestionPostgresSupport.pairedSession(jdbc, key);
            AuthenticatedAssessmentSession session =
                    new AuthenticatedAssessmentSession(sessionId, key.keyId(), key.spkiPublicKeyBase64());
            AssessmentBatch batch = AssessmentBatchFixtures.batch(key, sessionId, UUID.randomUUID(), 1, 2,
                    AssessmentBatchFixtures.genesisHash(), AssessmentBatchFixtures.genesisHash());

            List<Object> outcomes = Concurrently.run(DUPLICATE_CALLERS, () -> service.ingest(session, batch));

            List<AssessmentBatchReceipt> receipts = new ArrayList<>();
            for (Object outcome : outcomes) {
                if (outcome instanceof AssessmentBatchReceipt receipt) {
                    receipts.add(receipt);
                } else {
                    assertThat(outcome).as("iteration %d", iteration).isInstanceOf(RuntimeException.class);
                }
            }
            assertThat(receipts).as("iteration %d", iteration).isNotEmpty();
            assertThat(receipts).as("iteration %d", iteration).allMatch(receipt -> receipt.equals(receipts.get(0)));
            assertThat(batchRows(sessionId)).as("iteration %d", iteration).isEqualTo(1);
            assertThat(clientEvents(sessionId)).as("iteration %d", iteration).isEqualTo(2);
        }
    }

    @Test
    void concurrentConsecutiveBatchesNeverBreakTheChain() throws Exception {
        for (int iteration = 0; iteration < ITERATIONS; iteration++) {
            DeviceKeyFixture key = new DeviceKeyFixture();
            UUID sessionId = AssessmentIngestionPostgresSupport.pairedSession(jdbc, key);
            AuthenticatedAssessmentSession session =
                    new AuthenticatedAssessmentSession(sessionId, key.keyId(), key.spkiPublicKeyBase64());
            String genesis = AssessmentBatchFixtures.genesisHash();
            AssessmentBatch first = AssessmentBatchFixtures.batch(key, sessionId, UUID.randomUUID(), 1, 2,
                    genesis, genesis);
            AssessmentBatch second = AssessmentBatchFixtures.batch(key, sessionId, UUID.randomUUID(), 3, 4,
                    genesis, first.events().get(1).hash());

            AtomicInteger turn = new AtomicInteger();
            List<Object> outcomes = Concurrently.run(2,
                    () -> service.ingest(session, turn.getAndIncrement() == 0 ? first : second));

            for (Object outcome : outcomes) {
                if (outcome instanceof AssessmentIngestionException failure) {
                    assertThat(failure.category()).as("iteration %d", iteration)
                            .isEqualTo(AssessmentIngestionFailure.CHAIN_BREAK);
                }
            }
            int batches = batchRows(sessionId);
            assertThat(batches).as("iteration %d", iteration).isIn(1, 2);
            assertThat(clientEvents(sessionId)).as("iteration %d", iteration).isEqualTo(batches * 2);
            assertStoredChainIsContiguous(sessionId);
        }
    }

    private void assertStoredChainIsContiguous(UUID sessionId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT seq, prev_hash, event_hash
                  FROM assessment_events
                 WHERE session_id = ? AND stream = 'CLIENT'
                 ORDER BY seq
                """, sessionId);
        String previous = AssessmentBatchFixtures.genesisHash();
        long expectedSeq = 1;
        for (Map<String, Object> row : rows) {
            assertThat(((Number) row.get("seq")).longValue()).isEqualTo(expectedSeq);
            assertThat(((String) row.get("prev_hash")).trim()).isEqualTo(previous);
            previous = ((String) row.get("event_hash")).trim();
            expectedSeq++;
        }
    }

    private int batchRows(UUID sessionId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM assessment_batches WHERE session_id = ?",
                Integer.class, sessionId);
    }

    private int clientEvents(UUID sessionId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM assessment_events WHERE session_id = ? AND stream = 'CLIENT'",
                Integer.class, sessionId);
    }
}
