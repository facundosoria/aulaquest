package com.utn.socialnotifications.notifications.triggercatalog.routing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.utn.socialnotifications.common.security.OrganizationContext;
import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.channels.inapp.InAppChannel;
import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.repository.NotificationRepository;
import com.utn.socialnotifications.notifications.service.NotificationComposer;
import com.utn.socialnotifications.notifications.service.NotificationRecipientResolver;
import com.utn.socialnotifications.notifications.service.NotificationService;
import com.utn.socialnotifications.notifications.service.ProcessedEventGuard;
import com.utn.socialnotifications.notifications.templates.cache.ApprovedTemplateResolver;
import com.utn.socialnotifications.notifications.templates.engine.NotificationTemplateEngine;
import com.utn.socialnotifications.notifications.templates.engine.RenderedNotification;
import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import com.utn.socialnotifications.notifications.templates.model.TemplateStatus;
import com.utn.socialnotifications.notifications.templates.sanitizer.TemplateVariableSanitizer;
import com.utn.socialnotifications.notifications.templates.validation.VariableTypeCoercer;
import com.utn.socialnotifications.notifications.triggercatalog.cache.TriggerCatalogCache;
import com.utn.socialnotifications.notifications.triggercatalog.cache.TriggerCatalogCacheEntry;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerCatalog;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerChannel;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerStatus;
import com.utn.socialnotifications.notifications.triggercatalog.repository.TriggerCatalogRepository;
import com.utn.socialnotifications.notifications.triggercatalog.service.TriggerAuditService;
import com.utn.socialnotifications.notifications.triggercatalog.service.TriggerCatalogService;
import com.utn.socialnotifications.notifications.triggercatalog.sync.CacheSynchronizer;
import com.utn.socialnotifications.notifications.triggercatalog.template.TemplateReferenceStatus;
import com.utn.socialnotifications.notifications.triggercatalog.template.TemplateReferenceValidator;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import com.utn.socialnotifications.support.Organizations;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;

/**
 * T23 Concurrency & In-Flight Event Integration Test Suite:
 * Verifies hot template reassignment behavior while events are in flight, ensuring:
 * 1. Each event captures one coherent, immutable routing decision (CONC-01).
 * 2. Events resolved before cache replacement complete with old template V1 (CONC-02).
 * 3. Events resolved after cache replacement complete with new template V2 (CONC-03).
 * 4. An event never mixes configuration (e.g. title from V1 and body from V2) (CONC-04).
 * 5. Reassignment does not cancel, drop, or duplicate in-flight events (CONC-05, CONC-06, CONC-11).
 * 6. Failed reassignment leaves cache and persistence in the previous valid state (CONC-07).
 * 7. Out-of-order/stale cache sync operations cannot overwrite newer committed configurations (CONC-08, CONC-09).
 * 8. Deterministic synchronization via latches instead of flaky thread sleeps (CONC-10).
 */
class TriggerHotReassignmentConcurrencyTest {

    private static final String CURSO_NUEVO = "CURSO_NUEVO";
    private static final String TPL_CURSO_V1 = "TPL_CURSO_V1";
    private static final String TPL_CURSO_V2 = "TPL_CURSO_V2";
    private static final String TPL_CURSO_V3 = "TPL_CURSO_V3";
    private static final String TPL_INVALID = "TPL_INVALID";

    private static final Set<String> ALLOWED_EVENT_TYPES = Set.of(CURSO_NUEVO);

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private final TriggerCatalogCache triggerCache = new TriggerCatalogCache(new SimpleMeterRegistry());
    private final TriggerResolver triggerResolver = new TriggerResolver(triggerCache);
    private final TriggerSkipLogger triggerSkipLogger = new TriggerSkipLogger(objectMapper);

    private final Map<String, NotificationTemplate> approvedTemplates = new HashMap<>();
    private final NotificationRecipientResolver recipientResolver =
            new NotificationRecipientResolver(Organizations.acceptingDirectory());

    private final NotificationComposer notificationComposer = new NotificationComposer(
            recipientResolver,
            new NotificationTemplateEngine(
                    evType -> Optional.empty(),
                    new TemplateVariableSanitizer(),
                    new VariableTypeCoercer()
            ),
            objectMapper
    ) {
        @Override
        public List<Notification> compose(final EventEnvelope<?> envelope, final TriggerRoutingDecision.Active trigger) {
            NotificationTemplate tpl = approvedTemplates.get(trigger.templateId());
            if (tpl != null) {
                RenderedNotification rendered = new NotificationTemplateEngine(
                        evType -> Optional.of(tpl),
                        new TemplateVariableSanitizer(),
                        new VariableTypeCoercer()
                ).render(envelope.eventType(), (Map<String, Object>) envelope.payload());
                if (rendered.templateFound()) {
                    List<UUID> recipients = recipientResolver.resolve(envelope);
                    return recipients.stream()
                            .map(recipientId -> Notification.rendered(
                                    envelope, recipientId, Organizations.ORG_A, rendered.title(), rendered.body(), objectMapper))
                            .toList();
                }
            }
            return super.compose(envelope, trigger);
        }
    };

    private final NotificationRepository notificationRepository = mock(NotificationRepository.class);
    private final ProcessedEventGuard processedEventGuard = mock(ProcessedEventGuard.class);
    private final InAppChannel inAppChannel = mock(InAppChannel.class);

    private final List<Notification> savedNotifications = Collections.synchronizedList(new ArrayList<>());

    private final TriggerCatalogRepository catalogRepository = mock(TriggerCatalogRepository.class);
    private final TriggerAuditService auditService = mock(TriggerAuditService.class);

    private final Map<String, TemplateReferenceStatus> templateStatusMap = new HashMap<>();
    private final TemplateReferenceValidator templateValidator = tplId -> templateStatusMap.getOrDefault(tplId, TemplateReferenceStatus.NOT_FOUND);

    private TriggerCatalogService catalogService;
    private TriggerCatalog entity;

    @BeforeEach
    void setUp() {
        savedNotifications.clear();
        approvedTemplates.clear();
        templateStatusMap.clear();

        when(notificationRepository.save(any(Notification.class))).thenAnswer(invocation -> {
            Notification n = invocation.getArgument(0);
            savedNotifications.add(n);
            return n;
        });

        when(processedEventGuard.claim(any(), any())).thenReturn(true);

        // Prepare templates V1, V2 and V3
        Instant now = Instant.now();
        NotificationTemplate tplV1 = NotificationTemplate.builder()
                .templateId(TPL_CURSO_V1)
                .eventType(CURSO_NUEVO)
                .version(1)
                .titleTemplate("[V1] Curso: {{course_name}}")
                .bodyTemplate("[V1] Publicado el curso {{course_id}}.")
                .requiredVariables(List.of("course_id", "course_name"))
                .fallbackValues(Map.of())
                .variableTypes(Map.of())
                .status(TemplateStatus.APROBADA)
                .updatedByAdminId("admin-1")
                .updatedAt(now)
                .build();

        NotificationTemplate tplV2 = NotificationTemplate.builder()
                .templateId(TPL_CURSO_V2)
                .eventType(CURSO_NUEVO)
                .version(2)
                .titleTemplate("[V2] Novedad: {{course_name}}")
                .bodyTemplate("[V2] Disponible el curso {{course_id}}.")
                .requiredVariables(List.of("course_id", "course_name"))
                .fallbackValues(Map.of())
                .variableTypes(Map.of())
                .status(TemplateStatus.APROBADA)
                .updatedByAdminId("admin-1")
                .updatedAt(now.plusSeconds(60))
                .build();

        NotificationTemplate tplV3 = NotificationTemplate.builder()
                .templateId(TPL_CURSO_V3)
                .eventType(CURSO_NUEVO)
                .version(3)
                .titleTemplate("[V3] Especial: {{course_name}}")
                .bodyTemplate("[V3] Nuevo programa {{course_id}}.")
                .requiredVariables(List.of("course_id", "course_name"))
                .fallbackValues(Map.of())
                .variableTypes(Map.of())
                .status(TemplateStatus.APROBADA)
                .updatedByAdminId("admin-1")
                .updatedAt(now.plusSeconds(120))
                .build();

        approvedTemplates.put(TPL_CURSO_V1, tplV1);
        approvedTemplates.put(TPL_CURSO_V2, tplV2);
        approvedTemplates.put(TPL_CURSO_V3, tplV3);
        templateStatusMap.put(TPL_CURSO_V1, TemplateReferenceStatus.AVAILABLE);
        templateStatusMap.put(TPL_CURSO_V2, TemplateReferenceStatus.AVAILABLE);
        templateStatusMap.put(TPL_CURSO_V3, TemplateReferenceStatus.AVAILABLE);
        templateStatusMap.put(TPL_INVALID, TemplateReferenceStatus.NOT_FOUND);

        // Initial Trigger Entity & Cache Entry (V1)
        entity = new TriggerCatalog(
                UUID.randomUUID(),
                CURSO_NUEVO,
                "Notificación nuevo curso",
                TPL_CURSO_V1,
                TriggerStatus.ACTIVO,
                TriggerChannel.IN_APP,
                "admin-1",
                now,
                now,
                false
        );

        when(catalogRepository.findByTriggerId(CURSO_NUEVO)).thenAnswer(inv -> Optional.of(entity));
        when(catalogRepository.save(any(TriggerCatalog.class))).thenAnswer(inv -> {
            entity = inv.getArgument(0);
            return entity;
        });
        when(catalogRepository.saveAndFlush(any(TriggerCatalog.class))).thenAnswer(inv -> {
            entity = inv.getArgument(0);
            return entity;
        });
        when(catalogRepository.findAll()).thenAnswer(inv -> List.of(entity));

        // CacheSynchronizer immediately syncs cache for unit/integration tests
        CacheSynchronizer immediateSync = action -> action.run();

        catalogService = new TriggerCatalogService(
                catalogRepository,
                auditService,
                templateValidator,
                triggerCache,
                immediateSync
        );

        TriggerCatalogCacheEntry initialEntry = new TriggerCatalogCacheEntry(
                CURSO_NUEVO, "Notificación nuevo curso", TPL_CURSO_V1,
                TriggerStatus.ACTIVO, TriggerChannel.IN_APP, "admin-1", now
        );
        triggerCache.refresh(List.of(initialEntry));
    }

    @Test
    @DisplayName("Main Deterministic In-Flight Scenario: Event A completes with V1 while Event B resolves V2 after hot reassignment")
    void inFlightEventACompletesWithV1WhileEventBResolvesV2() throws Exception {
        UUID eventIdA = UUID.fromString("00000000-0000-0000-0000-00000000000a");
        UUID eventIdB = UUID.fromString("00000000-0000-0000-0000-00000000000b");
        UUID studentA = UUID.randomUUID();
        UUID studentB = UUID.randomUUID();

        CountDownLatch eventAResolved = new CountDownLatch(1);
        CountDownLatch allowEventACompletion = new CountDownLatch(1);

        // Spy TriggerGate to hook into the exact moment Event A resolves the trigger
        TriggerGate hookedGate = new TriggerGate(triggerResolver, triggerSkipLogger) {
            @Override
            public Optional<TriggerRoutingDecision.Active> route(final EventEnvelope<?> envelope) {
                Optional<TriggerRoutingDecision.Active> decision = super.route(envelope);
                if (envelope.eventId().equals(eventIdA)) {
                    eventAResolved.countDown();
                    try {
                        allowEventACompletion.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
                return decision;
            }
        };

        NotificationService serviceWithHook = new NotificationService(
                notificationRepository,
                processedEventGuard,
                inAppChannel,
                objectMapper,
                new SimpleMeterRegistry(),
                hookedGate,
                notificationComposer
        );

        EventEnvelope<Map<String, Object>> envelopeA = new EventEnvelope<>(
                eventIdA, CURSO_NUEVO, 1, Instant.now(), "tema-cursos",
                Organizations.ORG_A,
                Map.of("student_id", studentA.toString(), "course_id", "CS-101", "course_name", "Software")
        );

        EventEnvelope<Map<String, Object>> envelopeB = new EventEnvelope<>(
                eventIdB, CURSO_NUEVO, 1, Instant.now(), "tema-cursos",
                Organizations.ORG_A,
                Map.of("student_id", studentB.toString(), "course_id", "CS-102", "course_name", "Networks")
        );

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            // 1. Thread A starts Event A and pauses AFTER resolving V1
            Future<?> futureA = executor.submit(() -> {
                serviceWithHook.processEvent(envelopeA, mock(Acknowledgment.class), ALLOWED_EVENT_TYPES);
            });

            // Wait until Event A has definitively resolved its trigger
            assertTrue(eventAResolved.await(5, TimeUnit.SECONDS), "Event A must resolve its trigger within timeout");

            // 2. ADMIN reassigns trigger to V2 and cache synchronizes
            catalogService.update(CURSO_NUEVO, "admin-1", "Upgrade to V2 template", TPL_CURSO_V2, null);

            // Verify cache now points to V2
            assertEquals(TPL_CURSO_V2, triggerCache.lookup(CURSO_NUEVO).orElseThrow().templateId());

            // 3. Event B starts AFTER cache synchronization -> must resolve V2
            serviceWithHook.processEvent(envelopeB, mock(Acknowledgment.class), ALLOWED_EVENT_TYPES);

            // 4. Release Event A to finish processing
            allowEventACompletion.countDown();
            futureA.get(5, TimeUnit.SECONDS);

            // Verify final notifications
            assertEquals(2, savedNotifications.size(), "Both in-flight and post-update events must complete");

            Notification notificationA = savedNotifications.stream()
                    .filter(n -> n.getEventId().equals(eventIdA))
                    .findFirst()
                    .orElseThrow();

            Notification notificationB = savedNotifications.stream()
                    .filter(n -> n.getEventId().equals(eventIdB))
                    .findFirst()
                    .orElseThrow();

            // CONC-02 & CONC-04: Event A is entirely V1 (title + body)
            assertEquals("[V1] Curso: Software", notificationA.getTitle(), "Event A must keep V1 title");
            assertEquals("[V1] Publicado el curso CS-101.", notificationA.getBody(), "Event A must keep V1 body");

            // CONC-03 & CONC-04: Event B is entirely V2 (title + body)
            assertEquals("[V2] Novedad: Networks", notificationB.getTitle(), "Event B must use V2 title");
            assertEquals("[V2] Disponible el curso CS-102.", notificationB.getBody(), "Event B must use V2 body");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("CONC-04: An event must never produce a mixed configuration (e.g. title from V1 and body from V2)")
    void eventCapturesImmutableRoutingDecisionAndNeverMixesTemplates() {
        // A decision captured at resolution time stays immutable even if catalog cache changes multiple times
        TriggerRoutingDecision decision = triggerResolver.resolve(CURSO_NUEVO);
        assertTrue(decision instanceof TriggerRoutingDecision.Active);
        TriggerRoutingDecision.Active activeDecision = (TriggerRoutingDecision.Active) decision;

        assertEquals(TPL_CURSO_V1, activeDecision.templateId());

        // Change cache to V2 and then V3
        triggerCache.refresh(List.of(new TriggerCatalogCacheEntry(
                CURSO_NUEVO, "Desc", TPL_CURSO_V2, TriggerStatus.ACTIVO, TriggerChannel.IN_APP, "admin-1", Instant.now().plusSeconds(10)
        )));
        triggerCache.refresh(List.of(new TriggerCatalogCacheEntry(
                CURSO_NUEVO, "Desc", TPL_CURSO_V3, TriggerStatus.ACTIVO, TriggerChannel.IN_APP, "admin-1", Instant.now().plusSeconds(20)
        )));

        // The captured decision object itself has NOT mutated
        assertEquals(TPL_CURSO_V1, activeDecision.templateId(), "Captured routing decision must be immutable");
        assertEquals(TriggerChannel.IN_APP, activeDecision.channel());
    }

    @Test
    @DisplayName("Multiple Concurrent Events: Batch before reassignment keeps V1, batch after reassignment uses V2, 0 lost, 0 duplicates")
    void multipleConcurrentEventsBeforeAndAfterReassignmentCompleteWithoutLossOrDuplicates() throws Exception {
        int preEventsCount = 5;
        int postEventsCount = 5;
        int totalEvents = preEventsCount + postEventsCount;

        NotificationService service = new NotificationService(
                notificationRepository,
                processedEventGuard,
                inAppChannel,
                objectMapper,
                new SimpleMeterRegistry(),
                new TriggerGate(triggerResolver, triggerSkipLogger),
                notificationComposer
        );

        ExecutorService executor = Executors.newFixedThreadPool(6);
        try {
            CountDownLatch preLatch = new CountDownLatch(preEventsCount);

            // Dispatch first batch (resolved with V1)
            for (int i = 0; i < preEventsCount; i++) {
                final int idx = i;
                executor.submit(() -> {
                    EventEnvelope<Map<String, Object>> env = new EventEnvelope<>(
                            UUID.randomUUID(), CURSO_NUEVO, 1, Instant.now(), "tema-cursos",
                            Organizations.ORG_A,
                            Map.of("student_id", UUID.randomUUID().toString(), "course_id", "C-" + idx, "course_name", "Curso " + idx)
                    );
                    service.processEvent(env, mock(Acknowledgment.class), ALLOWED_EVENT_TYPES);
                    preLatch.countDown();
                });
            }

            assertTrue(preLatch.await(5, TimeUnit.SECONDS));

            // Reassign to V2
            approvedTemplates.put(CURSO_NUEVO, NotificationTemplate.builder()
                    .templateId(TPL_CURSO_V2)
                    .eventType(CURSO_NUEVO)
                    .version(2)
                    .titleTemplate("[V2] Novedad: {{course_name}}")
                    .bodyTemplate("[V2] Disponible el curso {{course_id}}.")
                    .requiredVariables(List.of("course_id", "course_name"))
                    .fallbackValues(Map.of())
                    .variableTypes(Map.of())
                    .status(TemplateStatus.APROBADA)
                    .updatedByAdminId("admin-1")
                    .updatedAt(Instant.now().plusSeconds(60))
                    .build());

            catalogService.update(CURSO_NUEVO, "admin-1", "Update to V2", TPL_CURSO_V2, null);

            CountDownLatch postLatch = new CountDownLatch(postEventsCount);

            // Dispatch second batch (resolved with V2)
            for (int i = 0; i < postEventsCount; i++) {
                final int idx = i + preEventsCount;
                executor.submit(() -> {
                    EventEnvelope<Map<String, Object>> env = new EventEnvelope<>(
                            UUID.randomUUID(), CURSO_NUEVO, 1, Instant.now(), "tema-cursos",
                            Organizations.ORG_A,
                            Map.of("student_id", UUID.randomUUID().toString(), "course_id", "C-" + idx, "course_name", "Curso " + idx)
                    );
                    service.processEvent(env, mock(Acknowledgment.class), ALLOWED_EVENT_TYPES);
                    postLatch.countDown();
                });
            }

            assertTrue(postLatch.await(5, TimeUnit.SECONDS));

            // Assertions
            assertEquals(totalEvents, savedNotifications.size(), "Exact total notifications generated with 0 loss");

            long v1Count = savedNotifications.stream().filter(n -> n.getTitle().startsWith("[V1]")).count();
            long v2Count = savedNotifications.stream().filter(n -> n.getTitle().startsWith("[V2]")).count();

            assertEquals(preEventsCount, v1Count, "All pre-reassignment events must use V1");
            assertEquals(postEventsCount, v2Count, "All post-reassignment events must use V2");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("CONC-07: Failed reassignment to invalid template leaves persistence and cache intact on V1")
    void failedReassignmentRejectsAndCannotContaminateCache() {
        // Attempt reassignment to invalid/unapproved template
        assertThrows(ApiException.class, () ->
                catalogService.update(CURSO_NUEVO, "admin-1", "Invalid attempt", TPL_INVALID, null)
        );

        // Persistence must stay V1
        assertEquals(TPL_CURSO_V1, entity.getTemplateId());

        // Cache must stay V1
        assertEquals(TPL_CURSO_V1, triggerCache.lookup(CURSO_NUEVO).orElseThrow().templateId());

        // Subsequent event must still resolve V1 without issue
        NotificationService service = new NotificationService(
                notificationRepository,
                processedEventGuard,
                inAppChannel,
                objectMapper,
                new SimpleMeterRegistry(),
                new TriggerGate(triggerResolver, triggerSkipLogger),
                notificationComposer
        );

        EventEnvelope<Map<String, Object>> envelope = new EventEnvelope<>(
                UUID.randomUUID(), CURSO_NUEVO, 1, Instant.now(), "tema-cursos",
                Organizations.ORG_A,
                Map.of("student_id", UUID.randomUUID().toString(), "course_id", "C-99", "course_name", "Security")
        );

        service.processEvent(envelope, mock(Acknowledgment.class), ALLOWED_EVENT_TYPES);

        assertEquals(1, savedNotifications.size());
        assertEquals("[V1] Curso: Security", savedNotifications.get(0).getTitle());
    }

    @Test
    @DisplayName("CONC-09: Out-of-order stale cache refresh cannot overwrite newer committed configuration")
    void staleCacheSynchronizationCannotOverwriteNewerCommittedState() {
        Instant t1 = Instant.now().plusSeconds(10);
        Instant t2 = Instant.now().plusSeconds(20);

        // Fresh commit updates to V2 with timestamp t2
        TriggerCatalogCacheEntry entryNewer = new TriggerCatalogCacheEntry(
                CURSO_NUEVO, "Desc", TPL_CURSO_V2, TriggerStatus.ACTIVO, TriggerChannel.IN_APP, "admin-1", t2
        );
        triggerCache.refresh(List.of(entryNewer));
        assertEquals(TPL_CURSO_V2, triggerCache.lookup(CURSO_NUEVO).orElseThrow().templateId());

        // Simulating a delayed, out-of-order after-commit callback from an earlier transaction carrying t1
        TriggerCatalogCacheEntry entryStale = new TriggerCatalogCacheEntry(
                CURSO_NUEVO, "Desc", TPL_CURSO_V1, TriggerStatus.ACTIVO, TriggerChannel.IN_APP, "admin-1", t1
        );
        triggerCache.refresh(List.of(entryStale));

        // Stale refresh was rejected by watermark check; cache stays V2
        assertEquals(TPL_CURSO_V2, triggerCache.lookup(CURSO_NUEVO).orElseThrow().templateId(),
                "Cache must reject older watermark and preserve newer committed configuration");
    }

    @Test
    @DisplayName("CONC-08: Highly concurrent reads during rapid template swaps observe coherent snapshots")
    void concurrentReadersDuringRapidTemplateSwapsAlwaysObserveCoherentSnapshots() throws Exception {
        int threads = 6;
        int iterations = 300;
        AtomicBoolean brokenState = new AtomicBoolean(false);
        CountDownLatch startLatch = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads + 1);

        try {
            // Writer thread rapidly alternates between V1, V2, and V3
            pool.submit(() -> {
                try {
                    startLatch.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                Instant base = Instant.now();
                for (int i = 0; i < iterations; i++) {
                    String tpl = (i % 2 == 0) ? TPL_CURSO_V2 : TPL_CURSO_V1;
                    triggerCache.refresh(List.of(new TriggerCatalogCacheEntry(
                            CURSO_NUEVO, "Desc", tpl, TriggerStatus.ACTIVO, TriggerChannel.IN_APP, "admin-1", base.plusSeconds(i)
                    )));
                }
            });

            // Reader threads resolving constantly
            for (int t = 0; t < threads; t++) {
                pool.submit(() -> {
                    try {
                        startLatch.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    for (int i = 0; i < iterations; i++) {
                        TriggerRoutingDecision decision = triggerResolver.resolve(CURSO_NUEVO);
                        if (!(decision instanceof TriggerRoutingDecision.Active active)) {
                            brokenState.set(true);
                        } else if (active.templateId() == null || active.channel() == null) {
                            brokenState.set(true);
                        } else if (!TPL_CURSO_V1.equals(active.templateId()) && !TPL_CURSO_V2.equals(active.templateId())) {
                            brokenState.set(true);
                        }
                    }
                });
            }

            startLatch.countDown();
            pool.shutdown();
            assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS), "Concurrent test must terminate promptly");
            assertFalse(brokenState.get(), "No reader must ever observe a null, torn, or invalid routing decision");
        } finally {
            pool.shutdownNow();
        }
    }
}
