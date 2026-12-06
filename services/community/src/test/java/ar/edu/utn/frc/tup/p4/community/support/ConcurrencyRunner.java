package ar.edu.utn.frc.tup.p4.community.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Runs an action from several threads released at once by a shared latch, so concurrency tests
 * exercise a real race instead of threads starting one after another.
 */
public final class ConcurrencyRunner {

    private ConcurrencyRunner() {
    }

    /**
     * Runs {@code action} once per thread, all released together, and waits for every thread to
     * finish before returning. Fails the test if a thread does not finish within {@code timeout}.
     *
     * @param threads number of threads to run the action from
     * @param timeout how long to wait for each thread, and for the pool to shut down
     * @param action the action each thread runs
     * @throws Exception if a thread is interrupted while waiting to start or finish
     */
    public static void runConcurrently(final int threads, final java.time.Duration timeout, final Runnable action)
            throws Exception {
        final ExecutorService executor = Executors.newFixedThreadPool(threads);
        final CountDownLatch startLatch = new CountDownLatch(1);
        final List<Future<?>> futures = new ArrayList<>();

        try {
            for (int i = 0; i < threads; i++) {
                futures.add(executor.submit(() -> {
                    try {
                        startLatch.await();
                        action.run();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("Interrupted while waiting to start", e);
                    }
                }));
            }

            startLatch.countDown();
            for (Future<?> f : futures) {
                f.get(timeout.toSeconds(), TimeUnit.SECONDS);
            }
        } finally {
            startLatch.countDown();
            executor.shutdown();
            assertThat(executor.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        }
    }
}
