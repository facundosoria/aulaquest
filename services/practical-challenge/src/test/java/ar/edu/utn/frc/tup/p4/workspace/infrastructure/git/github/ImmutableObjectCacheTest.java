package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class ImmutableObjectCacheTest {

    @Test
    void returnsWhatWasStoredAndCountsHitsAndMisses() {
        ImmutableObjectCache<String> cache = new ImmutableObjectCache<>(10, 1000, String::length);

        assertThat(cache.get("a")).isEmpty();
        cache.put("a", "alpha");

        assertThat(cache.get("a")).contains("alpha");
        assertThat(cache.hitCount()).isEqualTo(1);
        assertThat(cache.missCount()).isEqualTo(1);
    }

    @Test
    void evictsTheLeastRecentlyUsedEntryPastTheEntryBound() {
        ImmutableObjectCache<String> cache = new ImmutableObjectCache<>(2, 1000, String::length);
        cache.put("a", "1");
        cache.put("b", "2");
        cache.get("a");
        cache.put("c", "3");

        assertThat(cache.get("b")).isEmpty();
        assertThat(cache.get("a")).contains("1");
        assertThat(cache.get("c")).contains("3");
        assertThat(cache.size()).isEqualTo(2);
    }

    @Test
    void evictsPastTheWeightBoundAndKeepsTheWeightAccurate() {
        ImmutableObjectCache<String> cache = new ImmutableObjectCache<>(10, 10, String::length);
        cache.put("a", "123456");
        cache.put("b", "1234");
        cache.put("c", "12345");

        assertThat(cache.get("a")).isEmpty();
        assertThat(cache.get("b")).contains("1234");
        assertThat(cache.get("c")).contains("12345");
        assertThat(cache.totalWeight()).isEqualTo(9);
    }

    @Test
    void doesNotStoreAValueHeavierThanTheWholeBudget() {
        ImmutableObjectCache<String> cache = new ImmutableObjectCache<>(10, 4, String::length);
        cache.put("small", "12");
        cache.put("huge", "1234567890");

        assertThat(cache.get("huge")).isEmpty();
        assertThat(cache.get("small")).contains("12");
    }

    @Test
    void replacingAnEntryDoesNotLeakItsWeight() {
        ImmutableObjectCache<String> cache = new ImmutableObjectCache<>(10, 100, String::length);
        cache.put("a", "12345");
        cache.put("a", "12");

        assertThat(cache.totalWeight()).isEqualTo(2);
        assertThat(cache.size()).isEqualTo(1);
    }

    @Test
    void aZeroEntryBoundDisablesTheCache() {
        ImmutableObjectCache<String> cache = new ImmutableObjectCache<>(0, 100, String::length);
        cache.put("a", "1");

        assertThat(cache.get("a")).isEmpty();
        assertThat(cache.size()).isZero();
    }

    @Test
    void staysConsistentUnderConcurrentUse() throws Exception {
        ImmutableObjectCache<String> cache = new ImmutableObjectCache<>(50, 500, String::length);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<?>> work = IntStream.range(0, 8).<Future<?>>mapToObj(worker -> pool.submit(() -> {
                for (int i = 0; i < 2000; i++) {
                    String key = "k" + (i % 80);
                    cache.put(key, "value-" + i % 7);
                    cache.get(key);
                }
            })).toList();
            for (Future<?> future : work) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(cache.size()).isLessThanOrEqualTo(50);
        assertThat(cache.totalWeight()).isLessThanOrEqualTo(500).isEqualTo(
                IntStream.range(0, 80).mapToObj(i -> cache.get("k" + i))
                        .filter(java.util.Optional::isPresent).mapToLong(v -> v.get().length()).sum());
    }
}
