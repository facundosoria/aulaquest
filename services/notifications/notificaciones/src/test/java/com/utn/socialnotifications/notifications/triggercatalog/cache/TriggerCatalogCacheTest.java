package com.utn.socialnotifications.notifications.triggercatalog.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerChannel;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerStatus;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TriggerCatalogCacheTest {

    private static final String TIMER_NAME = "app.cache.trigger_catalog.refresh";

    private SimpleMeterRegistry registry;
    private TriggerCatalogCache cache;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        cache = new TriggerCatalogCache(registry);
    }

    @AfterEach
    void tearDown() {
        registry.close();
    }

    private TriggerCatalogCacheEntry entry(final String triggerId) {
        return entry(triggerId, Instant.parse("2026-09-01T10:00:00Z"));
    }

    private TriggerCatalogCacheEntry entry(final String triggerId, final Instant updatedAt) {
        return new TriggerCatalogCacheEntry(
                triggerId,
                "Nuevo desafio publicado",
                "TPL_APROBADA",
                TriggerStatus.ACTIVO,
                TriggerChannel.IN_APP,
                "admin-1",
                updatedAt
        );
    }

    @Test
    void initiallyEmpty() {
        assertTrue(cache.getEntries().isEmpty(), "a fresh cache must expose no entries");
    }

    @Test
    void refreshSwapsEntriesAtomically() {
        cache.refresh(List.of(entry("AAA_DESAFIO"), entry("BBB_DESAFIO")));

        List<TriggerCatalogCacheEntry> entries = cache.getEntries();
        assertEquals(2, entries.size());
        assertEquals(List.of("AAA_DESAFIO", "BBB_DESAFIO"),
                entries.stream().map(TriggerCatalogCacheEntry::triggerId).toList());
    }

    @Test
    void refreshWithEmptyListOnColdCacheStaysEmpty() {
        cache.refresh(List.of());
        assertTrue(cache.getEntries().isEmpty(), "an empty refresh on a cold cache must stay empty");
    }

    @Test
    void refreshWithEmptyListDoesNotClobberPopulatedCache() {
        cache.refresh(List.of(entry("AAA_DESAFIO")));
        cache.refresh(List.of());
        assertEquals(List.of("AAA_DESAFIO"),
                cache.getEntries().stream().map(TriggerCatalogCacheEntry::triggerId).toList(),
                "a late/out-of-order empty refresh must not wipe a populated cache "
                        + "(catalog rows are never hard-deleted)");
    }

    @Test
    void exposedEntriesAreUnmodifiable() {
        cache.refresh(List.of(entry("AAA_DESAFIO")));
        assertThrows(UnsupportedOperationException.class,
                () -> cache.getEntries().add(entry("BBB_DESAFIO")));
    }

    @Test
    void concurrentRefreshAndReadNeverExposePartialSnapshots() throws Exception {
        List<List<TriggerCatalogCacheEntry>> batches = new ArrayList<>();
        for (int size = 1; size <= 8; size++) {
            List<TriggerCatalogCacheEntry> batch = new ArrayList<>();
            for (int i = 0; i < size; i++) {
                batch.add(entry("TRIGGER_" + i));
            }
            batches.add(batch);
        }
        Set<Integer> validSizes = Set.of(0, 1, 2, 3, 4, 5, 6, 7, 8);

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            executor.submit(() -> {
                awaitQuietly(start);
                for (int round = 0; round < 50; round++) {
                    for (List<TriggerCatalogCacheEntry> batch : batches) {
                        cache.refresh(batch);
                    }
                }
            });
            executor.submit(() -> {
                awaitQuietly(start);
                for (int sample = 0; sample < 100; sample++) {
                    int size = cache.getEntries().size();
                    assertTrue(validSizes.contains(size),
                            "reader must observe a whole snapshot, got partial size " + size);
                }
            });
            start.countDown();
            executor.shutdown();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS), "concurrent test must finish");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void refreshRecordsTimerSample() {
        cache.refresh(List.of(entry("AAA_DESAFIO")));
        cache.refresh(List.of(entry("AAA_DESAFIO"), entry("BBB_DESAFIO")));

        long count = registry.find(TIMER_NAME).timer().count();
        assertEquals(2, count, "every refresh must record one timer sample");
    }

    @Test
    void refreshIgnoresSnapshotOlderThanHeld() {
        Instant newer = Instant.parse("2026-09-02T10:00:00Z");
        Instant older = Instant.parse("2026-09-01T10:00:00Z");
        cache.refresh(List.of(entry("AAA_DESAFIO", newer)));
        cache.refresh(List.of(entry("BBB_DESAFIO", older)));

        assertEquals("AAA_DESAFIO", cache.lookup("AAA_DESAFIO").orElseThrow().triggerId());
        assertTrue(cache.lookup("BBB_DESAFIO").isEmpty(),
                "an out-of-order refresh with older data must not overwrite newer data");
        assertEquals(List.of("AAA_DESAFIO"),
                cache.getEntries().stream().map(TriggerCatalogCacheEntry::triggerId).toList());
    }

    @Test
    void refreshAppliesSnapshotNewerThanHeld() {
        Instant older = Instant.parse("2026-09-01T10:00:00Z");
        Instant newer = Instant.parse("2026-09-03T10:00:00Z");
        cache.refresh(List.of(entry("AAA_DESAFIO", older)));
        cache.refresh(List.of(entry("BBB_DESAFIO", newer)));

        assertEquals("BBB_DESAFIO", cache.lookup("BBB_DESAFIO").orElseThrow().triggerId());
        assertTrue(cache.lookup("AAA_DESAFIO").isEmpty(),
                "a genuinely newer refresh must fully replace the held snapshot");
        assertEquals(List.of("BBB_DESAFIO"),
                cache.getEntries().stream().map(TriggerCatalogCacheEntry::triggerId).toList());
    }

    @Test
    void snapshotLookupFindsOnlyCurrentTriggerIds() {
        cache.refresh(List.of(entry("AAA_DESAFIO"), entry("BBB_DESAFIO")));

        assertEquals("AAA_DESAFIO", cache.lookup("AAA_DESAFIO").orElseThrow().triggerId());
        assertTrue(cache.lookup("DESCONOCIDO").isEmpty(), "absent trigger must produce an empty result");
    }

    private void awaitQuietly(final CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for test start", exception);
        }
    }
}
