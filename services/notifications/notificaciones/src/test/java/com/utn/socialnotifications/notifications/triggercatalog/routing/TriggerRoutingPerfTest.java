package com.utn.socialnotifications.notifications.triggercatalog.routing;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.utn.socialnotifications.notifications.triggercatalog.cache.TriggerCatalogCache;
import com.utn.socialnotifications.notifications.triggercatalog.cache.TriggerCatalogCacheEntry;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerChannel;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerStatus;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * G02-T25: trigger lookup, validation and routing must complete in under 5 ms during event
 * processing, for the active, inactive and unknown paths alike.
 *
 * <p>The measured boundary is deliberately narrow, as the task defines it: it starts with an
 * already-deserialized {@code eventType} and stops at the routing decision. Kafka transport, JSON
 * deserialization, template rendering, notification persistence and In-App delivery are all outside
 * it, because they answer a different requirement. That is why this measures
 * {@link TriggerResolver#resolve(String)} and not the whole {@link TriggerGate}, whose skip logging
 * belongs to G02-T13.</p>
 *
 * <p>The assertion is on the average of many iterations after a warm-up, not on the slowest single
 * one: a lone GC pause on a shared CI runner says nothing about the routing path, while an average
 * above the budget does. The catalog is loaded with a realistic number of entries so the lookup is
 * not trivially fast, and the measured average is printed so a reviewer can see the real figure
 * instead of only a green tick.</p>
 */
@AnalyzeClasses(packages = "com.utn.socialnotifications.notifications.triggercatalog")
class TriggerRoutingPerfTest {

    /** The requirement itself: routing must resolve in under 5 ms per event. */
    private static final double ROUTING_BUDGET_MS = 5.0;

    private static final int CATALOG_ENTRY_COUNT = 1_000;
    private static final int WARM_UP_ITERATIONS = 2_000;
    private static final int MEASURED_ITERATIONS = 20_000;

    private static final String ACTIVE_TRIGGER = "CURSO_NUEVO";
    private static final String ACTIVE_TEMPLATE = "TPL_CURSO_V1";
    private static final String INACTIVE_TRIGGER = "RANKING_P10_ALERTA";
    private static final String UNKNOWN_TRIGGER = "EVENTO_DESCONOCIDO";

    /**
     * The routing hot path must stay in memory. Scoped to the two classes that run per event:
     * {@code TriggerCatalogWarmUp} lives in this package too and legitimately goes through the
     * service on startup, which is not the hot path.
     */
    @ArchTest
    static final ArchRule routingHotPathMustNotTouchPersistence =
            noClasses().that().haveSimpleName("TriggerResolver").or().haveSimpleName("TriggerCatalogCache")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "..triggercatalog.repository..",
                            "..triggercatalog.service..",
                            "java.sql..",
                            "javax.sql..",
                            "org.springframework.jdbc..",
                            "jakarta.persistence..");

    private SimpleMeterRegistry registry;
    private TriggerResolver resolver;

    /** Keeps the JIT from discarding the measured calls as dead code. */
    private long blackhole;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        TriggerCatalogCache cache = new TriggerCatalogCache(registry);
        cache.refresh(buildCatalog());
        resolver = new TriggerResolver(cache);
    }

    @AfterEach
    void tearDown() {
        registry.close();
    }

    private static List<TriggerCatalogCacheEntry> buildCatalog() {
        Instant base = Instant.parse("2026-09-01T10:00:00Z");
        List<TriggerCatalogCacheEntry> entries = new ArrayList<>(CATALOG_ENTRY_COUNT + 2);
        entries.add(entry(ACTIVE_TRIGGER, ACTIVE_TEMPLATE, TriggerStatus.ACTIVO, base));
        entries.add(entry(INACTIVE_TRIGGER, "TPL_P10", TriggerStatus.INACTIVO, base));
        for (int index = 0; index < CATALOG_ENTRY_COUNT; index++) {
            entries.add(entry("TRIGGER_" + String.format("%04d", index), "TPL_APROBADA",
                    TriggerStatus.ACTIVO, base.plusSeconds(index)));
        }
        return entries;
    }

    private static TriggerCatalogCacheEntry entry(final String triggerId, final String templateId,
                                                 final TriggerStatus status, final Instant updatedAt) {
        return new TriggerCatalogCacheEntry(triggerId, "Disparador " + triggerId, templateId,
                status, TriggerChannel.IN_APP, "admin-1", updatedAt);
    }

    private double averageRoutingMs(final String eventType) {
        for (int warmUp = 0; warmUp < WARM_UP_ITERATIONS; warmUp++) {
            blackhole += resolver.resolve(eventType).hashCode();
        }
        long start = System.nanoTime();
        for (int measured = 0; measured < MEASURED_ITERATIONS; measured++) {
            blackhole += resolver.resolve(eventType).hashCode();
        }
        long elapsedNanos = System.nanoTime() - start;
        double averageMs = (double) elapsedNanos / MEASURED_ITERATIONS / TimeUnit.MILLISECONDS.toNanos(1);
        System.out.printf("TriggerRoutingPerfTest: %s resolved in %.5f ms on average over %d iterations%n",
                eventType, averageMs, MEASURED_ITERATIONS);
        return averageMs;
    }

    private void assertWithinBudget(final String eventType, final double averageMs) {
        assertTrue(averageMs < ROUTING_BUDGET_MS, () -> "routing " + eventType + " averaged "
                + averageMs + " ms, over the " + ROUTING_BUDGET_MS + " ms budget of G02");
    }

    @Test
    @DisplayName("G02-T25: an active trigger resolves to its template and channel in under 5 ms")
    void activeTriggerRoutingStaysWithinBudget() {
        TriggerRoutingDecision decision = resolver.resolve(ACTIVE_TRIGGER);
        TriggerRoutingDecision.Active active =
                assertInstanceOf(TriggerRoutingDecision.Active.class, decision,
                        "an active trigger must produce an Active decision");
        assertEquals(ACTIVE_TRIGGER, active.triggerId());
        assertEquals(ACTIVE_TEMPLATE, active.templateId());
        assertEquals(TriggerChannel.IN_APP, active.channel());

        assertWithinBudget(ACTIVE_TRIGGER, averageRoutingMs(ACTIVE_TRIGGER));
    }

    @Test
    @DisplayName("G02-T25: an inactive trigger is rejected in under 5 ms, without resolving a template")
    void inactiveTriggerRoutingStaysWithinBudget() {
        TriggerRoutingDecision decision = resolver.resolve(INACTIVE_TRIGGER);
        TriggerRoutingDecision.Inactive inactive =
                assertInstanceOf(TriggerRoutingDecision.Inactive.class, decision,
                        "an inactive trigger must produce an Inactive decision, carrying no template");
        assertEquals(INACTIVE_TRIGGER, inactive.triggerId());

        assertWithinBudget(INACTIVE_TRIGGER, averageRoutingMs(INACTIVE_TRIGGER));
    }

    @Test
    @DisplayName("G02-T25: an unknown event type is rejected in under 5 ms")
    void unknownTriggerRoutingStaysWithinBudget() {
        assertInstanceOf(TriggerRoutingDecision.Unknown.class, resolver.resolve(UNKNOWN_TRIGGER),
                "an event type absent from the catalog must produce an Unknown decision");

        assertWithinBudget(UNKNOWN_TRIGGER, averageRoutingMs(UNKNOWN_TRIGGER));
    }
}
