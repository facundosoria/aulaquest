package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.core.task.TaskDecorator;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Verifies that the correlation ids survive the jump to another thread. */
class AsyncConfigTest {

    /** Decorator under test. */
    private final TaskDecorator decorator = new AsyncConfig().mdcTaskDecorator();

    @AfterEach
    void clearContext() {
        MDC.clear();
    }

    @Test
    void carriesTheRequestIdIntoTheAsyncThread() throws Exception {
        MDC.put("requestId", "abc-123");
        AtomicReference<String> seen = new AtomicReference<>();
        Runnable decorated = decorator.decorate(() -> seen.set(MDC.get("requestId")));

        Thread worker = new Thread(decorated);
        worker.start();
        worker.join();

        assertEquals("abc-123", seen.get());
    }

    @Test
    void leavesNoContextBehindOnTheWorkerThread() throws Exception {
        MDC.put("requestId", "abc-123");
        AtomicReference<String> afterRun = new AtomicReference<>("not run");
        Runnable decorated = decorator.decorate(() -> { });

        Thread worker = new Thread(() -> {
            decorated.run();
            afterRun.set(MDC.get("requestId"));
        });
        worker.start();
        worker.join();

        assertNull(afterRun.get());
    }

    @Test
    void worksWhenThereIsNoContextToCarry() throws Exception {
        AtomicReference<String> seen = new AtomicReference<>("not run");
        Runnable decorated = decorator.decorate(() -> seen.set(MDC.get("requestId")));

        Thread worker = new Thread(decorated);
        worker.start();
        worker.join();

        assertNull(seen.get());
    }

    @Test
    void materialExecutorIsSingleThreadedWithABoundedQueue() {
        ThreadPoolTaskExecutor executor = new AsyncConfig().courseMaterialExecutor(decorator);

        try {
            assertEquals(1, executor.getCorePoolSize());
            assertEquals(1, executor.getMaxPoolSize());
            assertEquals(1000, executor.getThreadPoolExecutor().getQueue().remainingCapacity());
        } finally {
            executor.shutdown();
        }
    }

    @Test
    void materialExecutorKeepsTheSubmissionOrder() throws Exception {
        ThreadPoolTaskExecutor executor = new AsyncConfig().courseMaterialExecutor(decorator);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        List<String> order = Collections.synchronizedList(new ArrayList<>());
        try {
            executor.execute(() -> {
                started.countDown();
                await(release);
                order.add("first");
            });
            assertTrue(started.await(1, TimeUnit.SECONDS));
            executor.execute(() -> order.add("retired"));
            executor.execute(() -> order.add("published"));
            release.countDown();
            executor.getThreadPoolExecutor().shutdown();
            assertTrue(executor.getThreadPoolExecutor().awaitTermination(2, TimeUnit.SECONDS));
            assertEquals(List.of("first", "retired", "published"), order);
        } finally {
            release.countDown();
            executor.shutdown();
        }
    }

    @Test
    void queueOrRejectQueuesWhenThereIsRoom() {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(1));
        try {
            AsyncConfig.queueOrReject(() -> { }, pool, 50);

            assertEquals(1, pool.getQueue().size());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void queueOrRejectRejectsAFullQueueAfterTheTimeout() {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(1));
        try {
            pool.getQueue().add(() -> { });

            assertThrows(RejectedExecutionException.class,
                    () -> AsyncConfig.queueOrReject(() -> { }, pool, 10));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void queueOrRejectRejectsAShutDownPool() {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(1));
        pool.shutdown();

        assertThrows(RejectedExecutionException.class,
                () -> AsyncConfig.queueOrReject(() -> { }, pool, 10));
    }

    @Test
    void queueOrRejectRestoresTheInterruptFlag() {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
                new InterruptingQueue());
        try {
            assertThrows(RejectedExecutionException.class,
                    () -> AsyncConfig.queueOrReject(() -> { }, pool, 10));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
            pool.shutdownNow();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static final class InterruptingQueue extends LinkedBlockingQueue<Runnable> {

        private static final long serialVersionUID = 1L;

        @Override
        public boolean offer(Runnable task, long timeout, TimeUnit unit) throws InterruptedException {
            throw new InterruptedException("test interruption");
        }
    }
}
