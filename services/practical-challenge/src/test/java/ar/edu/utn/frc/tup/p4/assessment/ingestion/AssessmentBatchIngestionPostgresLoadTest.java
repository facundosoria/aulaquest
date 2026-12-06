package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatch;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionLivenessService;
import ar.edu.utn.frc.tup.p4.assessment.store.JdbcServerEventAppender;
import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;
import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import com.zaxxer.hikari.HikariDataSource;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Load and stress of the signed-batch ingestion on a real PostgreSQL, behind a pool sized like
 * production (10 connections). It drives {@link AssessmentBatchIngestionService} directly, so it
 * measures verification, the per-session serialisation and the append, not HTTP or authentication.
 *
 * <p>Opt-in: it carries the {@code load} tag and is excluded from the normal build. Unlike the other
 * PostgreSQL tests it is not skipped without Docker: asking for the {@code load} profile and getting a green
 * build with nothing measured would be misleading, so it fails instead. Run it with
 * {@code ./mvnw -B -Pload -Djacoco.skip=true test}. Sizes and the latency budget can be overridden with
 * {@code -Dload.sessions}, {@code -Dload.batches}, {@code -Dload.events} and {@code -Dload.p95.ms}.
 * The report is written to {@code target/load-reports/ingestion-load.txt}.
 *
 * <p>The assertions are about correctness under load (nothing lost, nothing duplicated, every chain
 * contiguous, no error) plus a deliberately generous p95 budget; the numbers themselves are the product.
 */
@Tag("load")
class AssessmentBatchIngestionPostgresLoadTest {

    /** Connections of the pool, as in the production profile. */
    private static final int POOL_SIZE = 10;

    /** Concurrency steps of the stress ramp. */
    private static final int[] RAMP = {10, 25, 50, 100};

    /** Batches each session sends in a stress step. */
    private static final int RAMP_BATCHES = 3;

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(AssessmentBatchIngestionPostgresLoadTest.class);

    private static HikariDataSource pool;
    private static JdbcTemplate jdbc;
    private static AssessmentBatchIngestionService service;
    private static final List<String> REPORT = new ArrayList<>();

    @BeforeAll
    static void migrateAndBuildThePool() {
        AssessmentIngestionPostgresSupport.migrate(POSTGRES);
        pool = new HikariDataSource();
        pool.setJdbcUrl(POSTGRES.getJdbcUrl());
        pool.setUsername(POSTGRES.getUsername());
        pool.setPassword(POSTGRES.getPassword());
        pool.setMaximumPoolSize(POOL_SIZE);
        jdbc = new JdbcTemplate(pool);
        TransactionTemplate transactions = new TransactionTemplate(new DataSourceTransactionManager(pool));
        AssessmentIngestionProperties properties = new AssessmentIngestionProperties(1_048_576L, 500, 262_144L,
                new AssessmentIngestionProperties.RateLimit(10_000_000, Duration.ofMinutes(1)));
        service = new AssessmentBatchIngestionService(
                new JdbcAssessmentBatchAppendAdapter(jdbc, transactions, Duration.ofMinutes(10)), properties,
                new IngestionRateLimiter(properties, Clock.systemUTC()),
                new JdbcAssessmentRejectionEvidenceAdapter(new JdbcServerEventAppender(jdbc), transactions,
                        new RejectionEvidenceProperties(0)),
                mock(SessionLivenessService.class), Clock.systemUTC());
    }

    @AfterEach
    void resetEvidence() {
        AssessmentIngestionPostgresSupport.truncateEvidence(jdbc);
    }

    @AfterAll
    static void writeTheReportAndClosePool() throws IOException {
        if (pool != null) {
            pool.close();
        }
        Path report = Path.of("target", "load-reports", "ingestion-load.txt");
        Files.createDirectories(report.getParent());
        Files.write(report, REPORT);
        REPORT.forEach(System.out::println);
    }

    @Test
    void steadyLoadAppendsEverythingExactlyOnceWithinTheLatencyBudget() throws Exception {
        int sessions = Integer.getInteger("load.sessions", 20);
        int batches = Integer.getInteger("load.batches", 10);
        int events = Integer.getInteger("load.events", 10);
        long budgetMs = Long.getLong("load.p95.ms", 2_000L);
        // Warm the JIT, the pool and the plan caches so the measured run is not a cold start.
        drive("warmup", 5, 3, events);
        REPORT.remove(REPORT.size() - 1);
        AssessmentIngestionPostgresSupport.truncateEvidence(jdbc);

        Run run = drive("steady", sessions, batches, events);

        assertThat(run.errors()).as("failed ingests").isZero();
        assertStored(sessions, batches, events);
        assertThat(run.percentileMs(95)).as("p95 latency in ms").isLessThanOrEqualTo(budgetMs);
    }

    @Test
    void stressRampKeepsTheEvidenceConsistentAsConcurrencyOutgrowsThePool() throws Exception {
        for (int sessions : RAMP) {
            AssessmentIngestionPostgresSupport.truncateEvidence(jdbc);

            Run run = drive("ramp-" + sessions, sessions, RAMP_BATCHES, 10);

            assertThat(run.errors()).as("failed ingests at %d sessions", sessions).isZero();
            assertStored(sessions, RAMP_BATCHES, 10);
        }
    }

    private Run drive(String label, int sessions, int batches, int events) throws Exception {
        List<DeviceKeyFixture> keys = new ArrayList<>();
        List<AuthenticatedAssessmentSession> identities = new ArrayList<>();
        for (int index = 0; index < sessions; index++) {
            DeviceKeyFixture key = new DeviceKeyFixture();
            UUID sessionId = AssessmentIngestionPostgresSupport.pairedSession(jdbc, key);
            keys.add(key);
            identities.add(new AuthenticatedAssessmentSession(sessionId, key.keyId(), key.spkiPublicKeyBase64()));
        }
        List<Long> latencies = Collections.synchronizedList(new ArrayList<>());
        AtomicInteger errors = new AtomicInteger();
        AtomicReference<String> firstFailure = new AtomicReference<>();
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(sessions);
        List<Future<?>> pending = new ArrayList<>();
        for (int index = 0; index < sessions; index++) {
            AuthenticatedAssessmentSession identity = identities.get(index);
            DeviceKeyFixture key = keys.get(index);
            pending.add(executor.submit(() -> {
                go.await();
                // Like a real client: each batch is signed over the receipt hash of the previous one, and the
                // signing happens on the client, so only the ingest call is timed.
                String receiptHash = AssessmentBatchFixtures.genesisHash();
                String previousEventHash = AssessmentBatchFixtures.genesisHash();
                for (int batchIndex = 0; batchIndex < batches; batchIndex++) {
                    long first = (long) batchIndex * events + 1;
                    AssessmentBatch batch = AssessmentBatchFixtures.batch(key, identity.sessionId(),
                            UUID.randomUUID(), first, first + events - 1, receiptHash, previousEventHash);
                    long started = System.nanoTime();
                    try {
                        receiptHash = service.ingest(identity, batch).serverHash();
                        previousEventHash = batch.events().get(events - 1).hash();
                    } catch (RuntimeException failure) {
                        errors.incrementAndGet();
                        firstFailure.compareAndSet(null, failure.toString());
                        latencies.add(System.nanoTime() - started);
                        break;
                    }
                    latencies.add(System.nanoTime() - started);
                }
                return null;
            }));
        }
        long wallStart = System.nanoTime();
        go.countDown();
        long wall;
        try {
            for (Future<?> future : pending) {
                future.get(5, TimeUnit.MINUTES);
            }
            wall = System.nanoTime() - wallStart;
        } finally {
            executor.shutdownNow();
        }
        Run run = new Run(label, sessions, batches, events, new ArrayList<>(latencies), wall, errors.get());
        REPORT.add(run.summary() + (firstFailure.get() == null ? "" : "  first failure: " + firstFailure.get()));
        return run;
    }

    private void assertStored(int sessions, int batches, int events) {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM assessment_batches", Integer.class))
                .as("stored batches").isEqualTo(sessions * batches);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM assessment_events WHERE stream = 'CLIENT'", Integer.class))
                .as("stored client events").isEqualTo(sessions * batches * events);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM (
                    SELECT session_id FROM assessment_events WHERE stream = 'CLIENT'
                     GROUP BY session_id HAVING count(*) = ? AND max(seq) = ? AND min(seq) = 1
                ) contiguous
                """, Integer.class, batches * events, (long) batches * events))
                .as("sessions with a complete, gapless chain").isEqualTo(sessions);
    }

    /** Outcome of one driven scenario. */
    private record Run(String label, int sessions, int batches, int events, List<Long> nanos, long wallNanos,
            int errors) {

        double percentileMs(int percentile) {
            List<Long> sorted = new ArrayList<>(nanos);
            Collections.sort(sorted);
            int index = Math.min(sorted.size() - 1, (int) Math.ceil(percentile / 100.0 * sorted.size()) - 1);
            return sorted.get(Math.max(index, 0)) / 1_000_000.0;
        }

        String summary() {
            double seconds = wallNanos / 1_000_000_000.0;
            int total = sessions * batches;
            return String.format("%-10s sessions=%3d batches=%4d events/batch=%d  %.2fs  %.1f batches/s  "
                            + "%.0f events/s  p50=%.0fms p95=%.0fms p99=%.0fms max=%.0fms errors=%d",
                    label, sessions, total, events, seconds, total / seconds, total * events / seconds,
                    percentileMs(50), percentileMs(95), percentileMs(99), percentileMs(100), errors);
        }
    }
}
