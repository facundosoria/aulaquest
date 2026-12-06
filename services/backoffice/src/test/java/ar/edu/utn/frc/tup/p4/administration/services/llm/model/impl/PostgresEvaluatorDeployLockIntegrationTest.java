package ar.edu.utn.frc.tup.p4.administration.services.llm.model.impl;

import ar.edu.utn.frc.tup.p4.administration.exceptions.llm.model.LlmModelException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link PostgresEvaluatorDeployLock} on a real PostgreSQL: while one lock
 * holds the deploy over its connection, as a replica would, another one fails
 * fast without running its action; the lock can be taken again once it is
 * released, also after a failed action or inside an outer transaction.
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
class PostgresEvaluatorDeployLockIntegrationTest {

    /** Real PostgreSQL, same image as the project compose. */
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    /** Upper bound of a rejection that does not wait for the lock. */
    private static final Duration FAST_FAILURE = Duration.ofSeconds(5);

    private PostgresEvaluatorDeployLock replicaA;
    private PostgresEvaluatorDeployLock replicaB;

    @BeforeEach
    void setUp() {
        replicaA = newLock(newDataSource());
        replicaB = newLock(newDataSource());
    }

    @Test
    @DisplayName("A second replica fails fast with CONFLICT while the first one deploys, and deploys after it")
    void runExclusively_lockHeldByAnotherReplica_failsFastAndCanRetryAfterRelease() throws Exception {
        // GIVEN replica A is inside its deploy
        CountDownLatch aEntered = new CountDownLatch(1);
        CountDownLatch releaseA = new CountDownLatch(1);
        AtomicBoolean bEntered = new AtomicBoolean(false);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<String> first = pool.submit(() -> replicaA.runExclusively(() -> {
                aEntered.countDown();
                awaitQuietly(releaseA);
                return "A";
            }));
            assertTrue(aEntered.await(10, TimeUnit.SECONDS));

            // WHEN replica B starts its deploy meanwhile
            long startedAt = System.nanoTime();
            LlmModelException rejected = assertThrows(LlmModelException.class,
                    () -> replicaB.runExclusively(() -> {
                        bEntered.set(true);
                        return "B";
                    }));
            Duration waited = Duration.ofNanos(System.nanoTime() - startedAt);
            releaseA.countDown();

            // THEN B was rejected at once, without running its action, and deploys once A ended
            assertEquals(HttpStatus.CONFLICT, rejected.getStatusCode());
            assertEquals(PostgresEvaluatorDeployLock.DEPLOY_IN_PROGRESS_MESSAGE, rejected.getReason());
            assertTrue(waited.compareTo(FAST_FAILURE) < 0, "B waited " + waited);
            assertFalse(bEntered.get());
            assertEquals("A", first.get(10, TimeUnit.SECONDS));
            assertEquals("B", replicaB.runExclusively(() -> "B"));
        } finally {
            releaseA.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("A failed deploy releases the lock for the next one")
    void runExclusively_actionFails_lockIsReleased() {
        // GIVEN replica A fails inside its deploy
        assertThrows(IllegalStateException.class, () -> replicaA.runExclusively(() -> {
            throw new IllegalStateException("T07 rejected the deploy");
        }));

        // WHEN replica B deploys
        String next = replicaB.runExclusively(() -> "B");

        // THEN it took the lock
        assertEquals("B", next);
    }

    @Test
    @DisplayName("Inside an outer transaction the lock is released when the deploy ends, not when the outer one does")
    void runExclusively_insideOuterTransaction_releasesTheLockWhenTheDeployEnds() {
        // GIVEN replica A deploys inside an outer transaction of its own database
        DriverManagerDataSource dataSource = newDataSource();
        DataSourceTransactionManager transactionManager = new DataSourceTransactionManager(dataSource);
        PostgresEvaluatorDeployLock lockInTransaction = new PostgresEvaluatorDeployLock(
                new JdbcTemplate(dataSource), transactionManager);

        // WHEN replica B deploys after A's deploy but before the outer transaction ends
        String outcome = new TransactionTemplate(transactionManager).execute(outer ->
                lockInTransaction.runExclusively(() -> "A") + replicaB.runExclusively(() -> "B"));

        // THEN B was not rejected by a lock A's outer transaction still held
        assertEquals("AB", outcome);
    }

    private static DriverManagerDataSource newDataSource() {
        return new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    private static PostgresEvaluatorDeployLock newLock(DriverManagerDataSource dataSource) {
        return new PostgresEvaluatorDeployLock(new JdbcTemplate(dataSource),
                new DataSourceTransactionManager(dataSource));
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
