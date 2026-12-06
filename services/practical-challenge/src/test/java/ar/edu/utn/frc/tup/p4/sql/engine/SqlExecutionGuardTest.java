package ar.edu.utn.frc.tup.p4.sql.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

class SqlExecutionGuardTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

    private SqlExecutionGuard guard;

    @AfterEach
    void tearDown() {
        if (guard != null) {
            guard.shutdown();
        }
    }

    @SuppressWarnings("unchecked")
    private ObjectProvider<MeterRegistry> provider() {
        ObjectProvider<MeterRegistry> provider = org.mockito.Mockito.mock(ObjectProvider.class);
        org.mockito.Mockito.when(provider.getIfAvailable(org.mockito.ArgumentMatchers.any())).thenReturn(registry);
        return provider;
    }

    private SqlExecutionGuard guard(int pool, int queue, long timeoutMs, long memoryMb, int zombieLimit) {
        guard = new SqlExecutionGuard(new SqlProperties(true, pool, queue, 300, timeoutMs, 10_000, 100, memoryMb,
                200, 1000, 20_000, 1000, 30, zombieLimit, 2), provider());
        return guard;
    }

    @Test
    void returnsWhatTheWorkReturns() {
        String result = guard(2, 2, 1000, 512, 4).call(handle -> "done");
        assertThat(result).isEqualTo("done");
        assertThat(registry.get("sql.execution.duration").tag("outcome", "ok").timer().count()).isEqualTo(1);
    }

    @Test
    void passesTheFailureOfTheWorkThrough() {
        assertThatThrownBy(() -> guard(2, 2, 1000, 512, 4).call(handle -> {
            throw new IllegalArgumentException("boom");
        })).isInstanceOf(IllegalArgumentException.class).hasMessage("boom");
    }

    @Test
    void cancelsWorkThatRunsPastTheTimeout() {
        SqlExecutionGuard small = guard(2, 2, 200, 512, 4);
        AtomicBoolean cancelled = new AtomicBoolean();

        long start = System.nanoTime();
        assertThatThrownBy(() -> small.call(handle -> {
            handle.onCancel(() -> cancelled.set(true));
            while (!cancelled.get()) {
                Thread.sleep(5);
            }
            throw new IllegalStateException("cancelled from outside");
        })).isInstanceOfSatisfying(SqlGuardException.class,
                stopped -> assertThat(stopped.reason()).isEqualTo(SqlGuardException.Reason.TIMEOUT));
        long elapsed = (System.nanoTime() - start) / 1_000_000;

        assertThat(elapsed).isBetween(200L, 900L);
        assertThat(registry.get("sql.execution.timeout").counter().count()).isEqualTo(1.0);
        assertThat(registry.get("sql.execution.duration").tag("outcome", "timeout").timer().count()).isEqualTo(1);
    }

    @Test
    void closesTheDatabaseWhenCancellingIsNotEnough() {
        SqlExecutionGuard small = guard(2, 2, 100, 512, 4);
        AtomicBoolean killed = new AtomicBoolean();

        assertThatThrownBy(() -> small.call(handle -> {
            handle.onKill(() -> killed.set(true));
            while (!killed.get()) {
                Thread.sleep(5);
            }
            return null;
        })).isInstanceOf(SqlGuardException.class);
        assertThat(killed).isTrue();
    }

    @Test
    void stopsWorkThatAllocatesMoreThanItsQuota() {
        SqlExecutionGuard small = guard(2, 2, 5000, 32, 4);
        AtomicBoolean cancelled = new AtomicBoolean();

        assertThatThrownBy(() -> small.call(handle -> {
            handle.onCancel(() -> cancelled.set(true));
            List<byte[]> hoard = new ArrayList<>();
            while (!cancelled.get()) {
                hoard.add(new byte[1024 * 1024]);
                if (hoard.size() > 20) {
                    hoard.clear();
                }
                Thread.sleep(2);
            }
            return hoard.size();
        })).isInstanceOfSatisfying(SqlGuardException.class,
                stopped -> assertThat(stopped.reason()).isEqualTo(SqlGuardException.Reason.MEMORY));
    }

    @Test
    void refusesAtOnceWhenThePoolAndTheQueueAreFull() throws Exception {
        SqlExecutionGuard small = guard(1, 1, 5000, 512, 4);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch running = new CountDownLatch(1);
        ExecutorService callers = Executors.newFixedThreadPool(2);
        try {
            Future<String> first = callers.submit(() -> small.call(handle -> {
                running.countDown();
                release.await();
                return "first";
            }));
            running.await();
            Future<String> second = callers.submit(() -> small.call(handle -> "second"));
            Thread.sleep(100);

            long start = System.nanoTime();
            assertThatThrownBy(() -> small.call(handle -> "third")).isInstanceOfSatisfying(SqlGuardException.class,
                    refused -> assertThat(refused.reason()).isEqualTo(SqlGuardException.Reason.BUSY));
            assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(100);
            assertThat(registry.get("sql.execution.rejected").counter().count()).isEqualTo(1.0);

            release.countDown();
            assertThat(first.get(2, TimeUnit.SECONDS)).isEqualTo("first");
            assertThat(second.get(2, TimeUnit.SECONDS)).isEqualTo("second");
        } finally {
            release.countDown();
            callers.shutdownNow();
        }
    }

    @Test
    void refusesWorkThatWaitsLongerThanTheQueueAllows() throws Exception {
        SqlExecutionGuard small = guard(1, 4, 5000, 512, 4);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch running = new CountDownLatch(1);
        ExecutorService callers = Executors.newSingleThreadExecutor();
        try {
            callers.submit(() -> small.call(handle -> {
                running.countDown();
                release.await();
                return "slow";
            }));
            running.await();

            assertThatThrownBy(() -> small.call(handle -> "waiting")).isInstanceOfSatisfying(SqlGuardException.class,
                    refused -> assertThat(refused.reason()).isEqualTo(SqlGuardException.Reason.BUSY));
        } finally {
            release.countDown();
            callers.shutdownNow();
        }
    }

    @Test
    void countsWorkersThatIgnoreEveryStopAndRefusesNewWorkAtTheLimit() throws Exception {
        SqlExecutionGuard small = guard(1, 1, 100, 512, 1);
        AtomicBoolean stubborn = new AtomicBoolean(true);
        try {
            assertThatThrownBy(() -> small.call(handle -> {
                while (stubborn.get()) {
                    Thread.onSpinWait();
                }
                return null;
            })).isInstanceOfSatisfying(SqlGuardException.class,
                    stopped -> assertThat(stopped.reason()).isEqualTo(SqlGuardException.Reason.TIMEOUT));
            assertThat(small.zombieCount()).isEqualTo(1);

            assertThatThrownBy(() -> small.call(handle -> "new")).isInstanceOfSatisfying(SqlGuardException.class,
                    refused -> assertThat(refused.reason()).isEqualTo(SqlGuardException.Reason.BUSY));
        } finally {
            stubborn.set(false);
        }
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (small.zombieCount() > 0 && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertThat(small.zombieCount()).isZero();
        String recovered = small.call(handle -> "recovered");
        assertThat(recovered).isEqualTo("recovered");
    }

    @Test
    void aCloseThatBlocksDoesNotStopTheWatchdogFromLookingAtTheOthers() throws Exception {
        SqlExecutionGuard small = guard(3, 2, 200, 512, 4);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService callers = Executors.newFixedThreadPool(2);
        try {
            callers.submit(() -> small.call(handle -> {
                handle.onKill(() -> waitFor(release));
                waitFor(release);
                return null;
            }));
            // the first execution is past its timeout and its close is blocked
            Thread.sleep(450);
            AtomicBoolean cancelled = new AtomicBoolean();

            long start = System.nanoTime();
            assertThatThrownBy(() -> small.call(handle -> {
                handle.onCancel(() -> cancelled.set(true));
                while (!cancelled.get()) {
                    Thread.sleep(5);
                }
                throw new IllegalStateException("cancelled from outside");
            })).isInstanceOfSatisfying(SqlGuardException.class,
                    stopped -> assertThat(stopped.reason()).isEqualTo(SqlGuardException.Reason.TIMEOUT));
            long elapsed = (System.nanoTime() - start) / 1_000_000;

            // cancelled by the watchdog at its own timeout, not by the caller after the grace periods
            assertThat(elapsed).isLessThan(600L);
        } finally {
            release.countDown();
            callers.shutdownNow();
        }
    }

    @Test
    void aFailureThatIsNotAnExceptionDoesNotStopTheWatchdog() {
        SqlExecutionGuard small = guard(2, 2, 100, 512, 4);
        AtomicBoolean killed = new AtomicBoolean();

        assertThatThrownBy(() -> small.call(handle -> {
            handle.onCancel(() -> {
                throw new AssertionError("the cancellation failed hard");
            });
            handle.onKill(() -> killed.set(true));
            while (!killed.get()) {
                Thread.sleep(5);
            }
            return null;
        })).isInstanceOf(SqlGuardException.class);
        assertThat(killed).isTrue();
        assertThat(small.<String>call(handle -> "still watching")).isEqualTo("still watching");
    }

    private static void waitFor(CountDownLatch latch) {
        try {
            latch.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
