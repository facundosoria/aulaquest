package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkspaceAttemptGuardTest {

    private static final long TIMEOUT_SECONDS = 5L;

    private static final int STRIPES = 64;

    private static final long LOCK_TIMEOUT_MS = 3000L;

    private final WorkspaceAttemptGuard guard = new WorkspaceAttemptGuard(STRIPES, LOCK_TIMEOUT_MS);

    @Test
    void serializesTwoConcurrentCallsOnTheSameKey() throws Exception {
        AtomicInteger inside = new AtomicInteger();
        AtomicInteger maxInside = new AtomicInteger();
        CountDownLatch firstEntered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Runnable task = () -> guard.runWithLock("attempt-1", () -> {
                int now = inside.incrementAndGet();
                maxInside.accumulateAndGet(now, Math::max);
                firstEntered.countDown();
                awaitQuietly(release);
                inside.decrementAndGet();
                return null;
            });
            Future<?> first = pool.submit(task);
            Future<?> second = pool.submit(task);
            assertThat(firstEntered.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
            Thread.sleep(100L);

            assertThat(maxInside).hasValue(1);

            release.countDown();
            first.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            second.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void doesNotSerializeTwoCallsOnDifferentKeys() throws Exception {
        // "attempt-1" and "attempt-2" hash to different stripes of the fixed
        // array, so both must be able to run at the same time.
        CyclicBarrier bothInside = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> first = pool.submit(() -> guard.runWithLock("attempt-1",
                    () -> awaitBarrier(bothInside)));
            Future<?> second = pool.submit(() -> guard.runWithLock("attempt-2",
                    () -> awaitBarrier(bothInside)));

            first.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            second.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void timesOutWhenTheLockIsHeldLongerThanTheBoundedWait() throws Exception {
        WorkspaceAttemptGuard bounded = new WorkspaceAttemptGuard(STRIPES, 50L);
        CountDownLatch holding = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<?> holder = pool.submit(() -> bounded.runWithLock("attempt-1", () -> {
                holding.countDown();
                awaitQuietly(release);
                return null;
            }));
            assertThat(holding.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();

            assertThatThrownBy(() -> bounded.runWithLock("attempt-1", () -> "never"))
                    .isInstanceOf(RepositoryConflictException.class);

            release.countDown();
            holder.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    private static Void awaitBarrier(CyclicBarrier barrier) {
        try {
            barrier.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException("The two keys were serialized", e);
        }
        return null;
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
