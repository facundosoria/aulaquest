package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** SES-016 on real PostgreSQL: two instances never sweep at the same time, and the hold is always released. */
@Testcontainers(disabledWithoutDocker = true)
class DatabaseDeadlineSweepLockPostgresTest {

    private static final int TIMEOUT_SECONDS = 20;

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(DatabaseDeadlineSweepLockPostgresTest.class);

    private DatabaseDeadlineSweepLock instance() {
        return new DatabaseDeadlineSweepLock(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
    }

    @Test
    void theSecondInstanceSkipsTheSweepWhileTheFirstHoldsItAndRunsAfterwards() throws Exception {
        DatabaseDeadlineSweepLock first = instance();
        DatabaseDeadlineSweepLock second = instance();
        CountDownLatch holding = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger secondRuns = new AtomicInteger();
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<Boolean> firstRun = executor.submit(() -> first.runExclusive(() -> {
                holding.countDown();
                await(release);
            }));
            assertThat(holding.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();

            boolean ranWhileHeld = second.runExclusive(secondRuns::incrementAndGet);
            release.countDown();

            assertThat(ranWhileHeld).isFalse();
            assertThat(secondRuns).hasValue(0);
            assertThat(firstRun.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
            assertThat(second.runExclusive(secondRuns::incrementAndGet)).isTrue();
            assertThat(secondRuns).hasValue(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void aSweepThatFailsStillReleasesTheHold() {
        DatabaseDeadlineSweepLock first = instance();
        DatabaseDeadlineSweepLock second = instance();

        assertThatThrownBy(() -> first.runExclusive(() -> {
            throw new IllegalStateException("sweep failed");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(second.runExclusive(() -> { })).isTrue();
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
