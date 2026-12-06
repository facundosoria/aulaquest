package com.utn.tpi.roadmap.support;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;

/** Reparte N llamadas numeradas entre varios hilos y mide cuánto tardó cada una. */
public final class ConcurrentLoad {

    private ConcurrentLoad() {
    }

    /**
     * Ejecuta la llamada {@code 0..calls-1}, cada una exactamente una vez.
     *
     * @param threads hilos simultáneos
     * @param calls cantidad total de llamadas
     * @param task recibe el número de llamada
     * @return duración de cada llamada, en nanosegundos, en el orden de su número
     * @throws IllegalStateException si alguna llamada falla o el hilo se interrumpe
     */
    public static long[] run(int threads, int calls, IntConsumer task) {
        long[] nanos = new long[calls];
        AtomicInteger next = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> workers = new ArrayList<>();
            for (int worker = 0; worker < threads; worker++) {
                workers.add(pool.submit(() -> {
                    for (int call = next.getAndIncrement(); call < calls; call = next.getAndIncrement()) {
                        long start = System.nanoTime();
                        task.accept(call);
                        nanos[call] = System.nanoTime() - start;
                    }
                }));
            }
            for (Future<?> worker : workers) {
                worker.get();
            }
        } catch (ExecutionException e) {
            throw new IllegalStateException("Una llamada falló", e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Medición interrumpida", e);
        } finally {
            pool.shutdownNow();
        }
        return nanos;
    }
}
