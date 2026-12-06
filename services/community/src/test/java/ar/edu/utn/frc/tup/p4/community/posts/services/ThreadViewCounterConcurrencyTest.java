package ar.edu.utn.frc.tup.p4.community.posts.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ThreadViewCounterConcurrencyTest {

    @Test
    void simultaneousReadsOfTheSameReaderCountOnce() throws Exception {
        final ThreadViewCounter counter = new ThreadViewCounter(Duration.ofMinutes(30));
        final UUID postId = UUID.randomUUID();
        final UUID readerId = UUID.randomUUID();
        final UUID authorId = UUID.randomUUID();
        final int threads = 32;
        final AtomicInteger counted = new AtomicInteger();
        final CountDownLatch start = new CountDownLatch(1);
        final ExecutorService executor = Executors.newFixedThreadPool(threads);
        try {
            final List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(executor.submit(() -> {
                    start.await();
                    if (counter.shouldCount(postId, readerId, authorId)) {
                        counted.incrementAndGet();
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> f : futures) {
                f.get(10, TimeUnit.SECONDS);
            }
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
        assertThat(counted.get()).isEqualTo(1);
    }
}
