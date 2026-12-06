package ar.edu.utn.frc.tup.p4.workspace.application;

import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BoundedLoadingCacheTest {

    private static final int CALLERS = 8;

    @Test
    void aHitDoesNotCallTheLoaderAgain() {
        BoundedLoadingCache<String, String> cache = new BoundedLoadingCache<>(2, null, Clock.systemUTC());
        AtomicInteger loads = new AtomicInteger();

        String first = cache.get("a", () -> "v" + loads.incrementAndGet());
        String second = cache.get("a", () -> "v" + loads.incrementAndGet());

        assertThat(first).isEqualTo("v1");
        assertThat(second).isEqualTo("v1");
        assertThat(loads).hasValue(1);
    }

    @Test
    void evictsTheLeastRecentlyUsedEntryWhenTheBoundIsExceeded() {
        BoundedLoadingCache<String, String> cache = new BoundedLoadingCache<>(2, null, Clock.systemUTC());
        AtomicInteger loads = new AtomicInteger();
        cache.get("a", () -> "a" + loads.incrementAndGet());
        cache.get("b", () -> "b" + loads.incrementAndGet());
        cache.get("a", () -> "a" + loads.incrementAndGet());

        cache.get("c", () -> "c" + loads.incrementAndGet());

        assertThat(cache.size()).isEqualTo(2);
        assertThat(cache.get("a", () -> "reloaded")).isEqualTo("a1");
        assertThat(cache.get("b", () -> "reloaded")).isEqualTo("reloaded");
    }

    @Test
    void anEntryExpiresAfterTheTimeToLive() {
        MutableClock clock = new MutableClock();
        BoundedLoadingCache<String, String> cache = new BoundedLoadingCache<>(2, Duration.ofSeconds(10), clock);
        AtomicInteger loads = new AtomicInteger();

        cache.get("a", () -> "v" + loads.incrementAndGet());
        clock.advance(Duration.ofSeconds(9));
        assertThat(cache.get("a", () -> "v" + loads.incrementAndGet())).isEqualTo("v1");
        clock.advance(Duration.ofSeconds(1));

        assertThat(cache.get("a", () -> "v" + loads.incrementAndGet())).isEqualTo("v2");
    }

    @Test
    void aFailedLoadIsNotCachedAndTheNextCallLoadsAgain() {
        BoundedLoadingCache<String, String> cache = new BoundedLoadingCache<>(2, null, Clock.systemUTC());
        AtomicInteger loads = new AtomicInteger();

        assertThatThrownBy(() -> cache.get("a", () -> {
            loads.incrementAndGet();
            throw new IllegalStateException("provider down");
        })).isInstanceOf(IllegalStateException.class).hasMessage("provider down");
        String recovered = cache.get("a", () -> "ok" + loads.incrementAndGet());

        assertThat(recovered).isEqualTo("ok2");
        assertThat(loads).hasValue(2);
    }

    @Test
    void concurrentCallersShareASingleLoad() throws Exception {
        BoundedLoadingCache<String, String> cache = new BoundedLoadingCache<>(2, null, Clock.systemUTC());
        AtomicInteger loads = new AtomicInteger();
        CountDownLatch loaderStarted = new CountDownLatch(1);
        CountDownLatch releaseLoader = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(CALLERS);
        try {
            List<Future<String>> results = new ArrayList<>();
            results.add(pool.submit(() -> cache.get("a", () -> slowLoad(loads, loaderStarted, releaseLoader))));
            assertThat(loaderStarted.await(5, TimeUnit.SECONDS)).isTrue();
            for (int caller = 1; caller < CALLERS; caller++) {
                results.add(pool.submit(() -> cache.get("a", () -> "duplicate" + loads.incrementAndGet())));
            }
            releaseLoader.countDown();

            for (Future<String> result : results) {
                assertThat(result.get(5, TimeUnit.SECONDS)).isEqualTo("shared");
            }
            assertThat(loads).hasValue(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aWaiterDoesNotInheritTheFailureOfAnotherCallersLoad() throws Exception {
        BoundedLoadingCache<String, String> cache = new BoundedLoadingCache<>(2, null, Clock.systemUTC());
        AtomicInteger loads = new AtomicInteger();
        CountDownLatch loaderStarted = new CountDownLatch(1);
        CountDownLatch releaseLoader = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(CALLERS);
        try {
            Future<String> owner = pool.submit(() -> cache.get("a", () -> {
                loads.incrementAndGet();
                loaderStarted.countDown();
                await(releaseLoader);
                throw new IllegalStateException("boom");
            }));
            assertThat(loaderStarted.await(5, TimeUnit.SECONDS)).isTrue();
            Thread[] waiterThread = new Thread[1];
            Future<String> waiter = pool.submit(() -> {
                waiterThread[0] = Thread.currentThread();
                return cache.get("a", () -> "waiter-own-" + loads.incrementAndGet());
            });
            Awaitility.await().atMost(Duration.ofSeconds(5))
                    .until(() -> waiterThread[0] != null && waiterThread[0].getState() == Thread.State.WAITING);
            releaseLoader.countDown();

            assertThatThrownBy(() -> owner.get(5, TimeUnit.SECONDS)).hasRootCauseMessage("boom");
            assertThat(waiter.get(5, TimeUnit.SECONDS)).isEqualTo("waiter-own-2");
            assertThat(loads).hasValue(2);
            assertThat(cache.get("a", () -> "fresh")).isEqualTo("waiter-own-2");
        } finally {
            pool.shutdownNow();
        }
    }

    private static String slowLoad(AtomicInteger loads, CountDownLatch started, CountDownLatch release) {
        loads.incrementAndGet();
        started.countDown();
        await(release);
        return "shared";
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** Clock the test moves by hand. */
    static final class MutableClock extends Clock {

        private Instant now = Instant.parse("2026-10-17T10:00:00Z");

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
