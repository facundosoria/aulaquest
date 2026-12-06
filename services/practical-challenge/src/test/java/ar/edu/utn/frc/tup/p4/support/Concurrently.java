package ar.edu.utn.frc.tup.p4.support;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Runs the same call from several threads that a barrier releases at the same
 * moment, so they really overlap instead of running one after the other.
 */
public final class Concurrently {

    private static final int TIMEOUT_SECONDS = 30;

    private Concurrently() {
    }

    /**
     * Runs a call from several threads at once.
     * @param callers how many threads
     * @param call the call each thread makes
     * @return each call's result, or the runtime exception it threw
     * @throws Exception when a thread cannot be started or times out
     */
    public static <T> List<Object> run(int callers, Callable<T> call) throws Exception {
        CyclicBarrier barrier = new CyclicBarrier(callers);
        ExecutorService executor = Executors.newFixedThreadPool(callers);
        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (int i = 0; i < callers; i++) {
                futures.add(executor.submit(() -> {
                    barrier.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
                    try {
                        return call.call();
                    } catch (RuntimeException failure) {
                        return failure;
                    }
                }));
            }
            List<Object> outcomes = new ArrayList<>();
            for (Future<Object> future : futures) {
                outcomes.add(future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }
            return outcomes;
        } finally {
            executor.shutdownNow();
        }
    }
}
