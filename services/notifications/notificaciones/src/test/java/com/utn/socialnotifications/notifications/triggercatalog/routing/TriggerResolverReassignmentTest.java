package com.utn.socialnotifications.notifications.triggercatalog.routing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.notifications.triggercatalog.cache.TriggerCatalogCache;
import com.utn.socialnotifications.notifications.triggercatalog.cache.TriggerCatalogCacheEntry;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerChannel;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerStatus;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

/**
 * G02-T14: an event resolved before a template reassignment may finish with the old template,
 * while events resolved after the synchronized replacement must use the new one, with no null or
 * partially updated configuration.
 */
class TriggerResolverReassignmentTest {

    private static final String EVENT = "CURSO_NUEVO";
    private static final Instant BEFORE = Instant.parse("2026-09-01T10:00:00Z");
    private static final Instant AFTER = Instant.parse("2026-09-01T11:00:00Z");

    private final TriggerCatalogCache cache = new TriggerCatalogCache(new SimpleMeterRegistry());
    private final TriggerResolver resolver = new TriggerResolver(cache);

    private static TriggerCatalogCacheEntry entry(final String templateId, final Instant updatedAt) {
        return new TriggerCatalogCacheEntry(EVENT, "Nuevo curso", templateId, TriggerStatus.ACTIVO,
                TriggerChannel.IN_APP, "admin-1", updatedAt);
    }

    @Test
    void eventsResolvedBeforeAndAfterReassignmentUseTheirOwnTemplate() {
        cache.refresh(List.of(entry("TPL_CURSO_V1", BEFORE)));
        TriggerRoutingDecision resolvedBefore = resolver.resolve(EVENT);

        cache.refresh(List.of(entry("TPL_CURSO_V2", AFTER)));
        TriggerRoutingDecision resolvedAfter = resolver.resolve(EVENT);

        assertEquals(new TriggerRoutingDecision.Active(EVENT, "TPL_CURSO_V1", TriggerChannel.IN_APP), resolvedBefore);
        assertEquals(new TriggerRoutingDecision.Active(EVENT, "TPL_CURSO_V2", TriggerChannel.IN_APP), resolvedAfter);
    }

    @Test
    void aDecisionAlreadyTakenStaysCoherentWhenTheCacheIsReplaced() {
        cache.refresh(List.of(entry("TPL_CURSO_V1", BEFORE)));
        TriggerRoutingDecision inFlight = resolver.resolve(EVENT);

        cache.refresh(List.of(entry("TPL_CURSO_V2", AFTER)));

        assertEquals("TPL_CURSO_V1", ((TriggerRoutingDecision.Active) inFlight).templateId(),
                "an already resolved event must keep the template it started with");
    }

    @Test
    void concurrentResolutionsAlwaysSeeACoherentSnapshot() throws InterruptedException {
        cache.refresh(List.of(entry("TPL_CURSO_V1", BEFORE)));
        int workers = 6;
        int iterations = 400;
        AtomicBoolean incoherent = new AtomicBoolean(false);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(workers + 1);
        try {
            pool.submit(() -> {
                for (int i = 0; i < iterations; i++) {
                    cache.refresh(List.of(entry(i % 2 == 0 ? "TPL_CURSO_V2" : "TPL_CURSO_V1",
                            i % 2 == 0 ? AFTER : BEFORE)));
                }
            });
            for (int w = 0; w < workers; w++) {
                pool.submit(() -> {
                    try {
                        start.await();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                    for (int i = 0; i < iterations; i++) {
                        TriggerRoutingDecision decision = resolver.resolve(EVENT);
                        if (!(decision instanceof TriggerRoutingDecision.Active active)) {
                            incoherent.set(true);
                        } else if (active.templateId() == null || active.triggerId() == null) {
                            incoherent.set(true);
                        }
                    }
                });
            }
            start.countDown();
            pool.shutdown();
            assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS), "workers must finish");
        } finally {
            pool.shutdownNow();
        }
        assertNotNull(cache.getEntries());
        assertTrue(!incoherent.get(), "every concurrent resolution must see a coherent snapshot");
    }
}
