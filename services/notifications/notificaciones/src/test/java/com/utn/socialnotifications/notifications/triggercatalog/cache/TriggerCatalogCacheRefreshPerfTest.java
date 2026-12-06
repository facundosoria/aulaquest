package com.utn.socialnotifications.notifications.triggercatalog.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerChannel;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerStatus;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Deterministic performance evidence for the cache refresh budget (task #932).
 *
 * <p>Validates requirement "a cache refresh MUST complete in &lt;100 ms" with a warm-up phase, a
 * measured phase and a wide margin: the asserted average is 80 ms against the 100 ms budget. The
 * snapshot is consumed after the run and the Micrometer timer is checked, so the test proves both
 * the latency budget and the runtime observability evidence.
 */
class TriggerCatalogCacheRefreshPerfTest {

    private static final String TIMER_NAME = "app.cache.trigger_catalog.refresh";
    private static final String TRIGGER_ID_PREFIX = "TRIGGER_";
    private static final int CATALOG_ENTRY_COUNT = 1_000;
    private static final int WARM_UP_REFRESHES = 10;
    private static final int MEASURED_REFRESHES = 100;
    private static final double REFRESH_BUDGET_MS = 100.0;
    private static final double REFRESH_BUDGET_MARGIN_MS = 80.0;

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

    private List<TriggerCatalogCacheEntry> buildCatalog() {
        Instant base = Instant.parse("2026-09-01T10:00:00Z");
        List<TriggerCatalogCacheEntry> entries = new ArrayList<>(CATALOG_ENTRY_COUNT);
        for (int index = 0; index < CATALOG_ENTRY_COUNT; index++) {
            entries.add(new TriggerCatalogCacheEntry(
                    TRIGGER_ID_PREFIX + String.format("%04d", index),
                    "Nuevo desafio publicado " + index,
                    "TPL_APROBADA",
                    TriggerStatus.ACTIVO,
                    TriggerChannel.IN_APP,
                    "admin-1",
                    base.plusSeconds(index)
            ));
        }
        return entries;
    }

    @Test
    void refreshAverageStaysUnderBudgetAfterWarmUp() {
        List<TriggerCatalogCacheEntry> entries = buildCatalog();

        for (int warmUp = 0; warmUp < WARM_UP_REFRESHES; warmUp++) {
            cache.refresh(entries);
        }

        long totalElapsedNanos = 0;
        for (int measured = 0; measured < MEASURED_REFRESHES; measured++) {
            long start = System.nanoTime();
            cache.refresh(entries);
            totalElapsedNanos += System.nanoTime() - start;
        }

        double averageRefreshMs =
                (double) totalElapsedNanos / MEASURED_REFRESHES / TimeUnit.MILLISECONDS.toNanos(1);
        System.out.printf("TriggerCatalogCacheRefreshPerfTest: average refresh of %d entries: %.3f ms%n",
                CATALOG_ENTRY_COUNT, averageRefreshMs);

        List<TriggerCatalogCacheEntry> snapshot = cache.getEntries();
        assertEquals(CATALOG_ENTRY_COUNT, snapshot.size(),
                "the measured refreshes must leave a fully populated snapshot");
        assertEquals(TRIGGER_ID_PREFIX + "0000",
                snapshot.getFirst().triggerId(), "first catalog entry must be the first trigger");
        assertEquals(TRIGGER_ID_PREFIX + "0999",
                snapshot.getLast().triggerId(), "last catalog entry must be the last trigger");
        assertEquals(TRIGGER_ID_PREFIX + "0000",
                cache.lookup(TRIGGER_ID_PREFIX + "0000").orElseThrow().triggerId(),
                "the snapshot index must still resolve the first trigger");

        assertTrue(averageRefreshMs < REFRESH_BUDGET_MARGIN_MS,
                "average refresh of " + CATALOG_ENTRY_COUNT + " entries must stay under "
                        + REFRESH_BUDGET_MARGIN_MS + " ms (budget " + REFRESH_BUDGET_MS + " ms), "
                        + "measured average was " + averageRefreshMs + " ms");
    }

    @Test
    void refreshRecordsTimerRuntimeEvidence() {
        List<TriggerCatalogCacheEntry> entries = buildCatalog();

        for (int refresh = 0; refresh < MEASURED_REFRESHES; refresh++) {
            cache.refresh(entries);
        }

        Timer timer = registry.find(TIMER_NAME).timer();
        assertNotNull(timer, "the refresh timer must be registered under " + TIMER_NAME);
        assertEquals(MEASURED_REFRESHES, timer.count(),
                "every refresh must record one timer sample");
        assertTrue(timer.totalTime(TimeUnit.NANOSECONDS) > 0.0,
                "recorded refresh samples must carry a measurable duration");
    }
}