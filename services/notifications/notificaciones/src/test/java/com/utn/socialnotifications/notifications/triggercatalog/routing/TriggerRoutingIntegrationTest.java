package com.utn.socialnotifications.notifications.triggercatalog.routing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.utn.socialnotifications.common.security.OrganizationContext;
import com.utn.socialnotifications.notifications.channels.inapp.InAppChannel;
import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.repository.NotificationRepository;
import com.utn.socialnotifications.notifications.service.NotificationComposer;
import com.utn.socialnotifications.notifications.service.NotificationRecipientResolver;
import com.utn.socialnotifications.notifications.service.NotificationService;
import com.utn.socialnotifications.notifications.service.ProcessedEventGuard;
import com.utn.socialnotifications.notifications.templates.cache.ApprovedTemplateResolver;
import com.utn.socialnotifications.notifications.templates.engine.NotificationTemplateEngine;
import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import com.utn.socialnotifications.notifications.templates.model.TemplateStatus;
import com.utn.socialnotifications.notifications.templates.sanitizer.TemplateVariableSanitizer;
import com.utn.socialnotifications.notifications.templates.validation.VariableTypeCoercer;
import com.utn.socialnotifications.notifications.triggercatalog.cache.TriggerCatalogCache;
import com.utn.socialnotifications.notifications.triggercatalog.cache.TriggerCatalogCacheEntry;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerChannel;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerStatus;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.support.Acknowledgment;

/**
 * T22 Integration Test Suite: verifies runtime notification routing through the Trigger Catalog
 * (TriggerResolver, TriggerCatalogCache, TriggerGate, NotificationComposer, NotificationTemplateEngine,
 * and NotificationService), confirming the central runtime rule:
 * Evento -> Trigger -> Template -> Canal.
 *
 * Rules verified: ROUTE-TEST-01 to ROUTE-TEST-14.
 */
class TriggerRoutingIntegrationTest {

    private static final String CURSO_NUEVO = "CURSO_NUEVO";
    private static final String RANKING_P10_ALERTA = "RANKING_P10_ALERTA";
    private static final String DESAFIO_NUEVO = "DESAFIO_NUEVO";
    private static final String EVENTO_DESCONOCIDO = "EVENTO_DESCONOCIDO";

    private static final String TPL_CURSO_V1 = "TPL_CURSO_V1";
    private static final String TPL_P10 = "TPL_P10";
    private static final String TPL_DESAFIO = "TPL_DESAFIO";

    private static final Set<String> ALLOWED_EVENT_TYPES = Set.of(
            CURSO_NUEVO, RANKING_P10_ALERTA, DESAFIO_NUEVO, EVENTO_DESCONOCIDO
    );

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private final TriggerCatalogCache triggerCache = new TriggerCatalogCache(new SimpleMeterRegistry());
    private final TriggerResolver triggerResolver = new TriggerResolver(triggerCache);
    private final TriggerSkipLogger triggerSkipLogger = new TriggerSkipLogger(objectMapper);
    private final TriggerGate triggerGate = new TriggerGate(triggerResolver, triggerSkipLogger);

    private final Map<String, NotificationTemplate> approvedTemplates = new HashMap<>();
    private final ApprovedTemplateResolver approvedTemplateResolver = eventType -> Optional.ofNullable(approvedTemplates.get(eventType));
    private final NotificationTemplateEngine templateEngine = new NotificationTemplateEngine(
            approvedTemplateResolver, new TemplateVariableSanitizer(), new VariableTypeCoercer()
    );

    private final UUID adminId = UUID.randomUUID();
    private final NotificationRecipientResolver recipientResolver =
            new NotificationRecipientResolver(Organizations.acceptingDirectory());
    private final NotificationComposer notificationComposer =
            new NotificationComposer(recipientResolver, templateEngine, objectMapper);

    private final NotificationRepository notificationRepository = mock(NotificationRepository.class);
    private final ProcessedEventGuard processedEventGuard = mock(ProcessedEventGuard.class);
    private final InAppChannel inAppChannel = mock(InAppChannel.class);

    private final List<Notification> savedNotifications = Collections.synchronizedList(new ArrayList<>());

    private NotificationService notificationService;

    private Logger skipLoggerUnderlying;
    private ListAppender<ILoggingEvent> skipLogAppender;

    @BeforeEach
    void setUp() {
        savedNotifications.clear();

        when(notificationRepository.save(any(Notification.class))).thenAnswer(invocation -> {
            Notification n = invocation.getArgument(0);
            savedNotifications.add(n);
            return n;
        });

        when(processedEventGuard.claim(any(), any())).thenReturn(true);

        notificationService = new NotificationService(
                notificationRepository,
                processedEventGuard,
                inAppChannel,
                objectMapper,
                new SimpleMeterRegistry(),
                triggerGate,
                notificationComposer
        );

        // Attach log appender to verify structured skip logs
        skipLoggerUnderlying = (Logger) LoggerFactory.getLogger(TriggerSkipLogger.class);
        skipLogAppender = new ListAppender<>();
        skipLogAppender.start();
        skipLoggerUnderlying.addAppender(skipLogAppender);

        setUpCatalogAndTemplates();
    }

    @AfterEach
    void tearDown() {
        skipLoggerUnderlying.detachAppender(skipLogAppender);
    }

    private void setUpCatalogAndTemplates() {
        Instant now = Instant.now();

        // 1. Prepare runtime test fixtures (ROUTE-TEST-01, ROUTE-TEST-02)
        TriggerCatalogCacheEntry cursoNuevo = new TriggerCatalogCacheEntry(
                CURSO_NUEVO, "Notificación de nuevo curso", TPL_CURSO_V1,
                TriggerStatus.ACTIVO, TriggerChannel.IN_APP, "admin-1", now
        );

        TriggerCatalogCacheEntry rankingP10 = new TriggerCatalogCacheEntry(
                RANKING_P10_ALERTA, "Alerta ranking top 10", TPL_P10,
                TriggerStatus.INACTIVO, TriggerChannel.IN_APP, "admin-1", now
        );

        TriggerCatalogCacheEntry desafioNuevo = new TriggerCatalogCacheEntry(
                DESAFIO_NUEVO, "Nuevo desafío práctico", TPL_DESAFIO,
                TriggerStatus.ACTIVO, TriggerChannel.IN_APP, "admin-1", now
        );

        triggerCache.refresh(List.of(cursoNuevo, rankingP10, desafioNuevo));

        // Templates configuration
        NotificationTemplate tplCurso = NotificationTemplate.builder()
                .templateId(TPL_CURSO_V1)
                .eventType(CURSO_NUEVO)
                .version(1)
                .titleTemplate("Nuevo Curso: {{course_name}}")
                .bodyTemplate("El curso {{course_id}} ha sido publicado.")
                .requiredVariables(List.of("course_id", "course_name"))
                .fallbackValues(Map.of())
                .variableTypes(Map.of())
                .status(TemplateStatus.APROBADA)
                .updatedByAdminId("admin-1")
                .updatedAt(now)
                .build();

        NotificationTemplate tplP10 = NotificationTemplate.builder()
                .templateId(TPL_P10)
                .eventType(RANKING_P10_ALERTA)
                .version(1)
                .titleTemplate("Top 10 alcanzado")
                .bodyTemplate("¡Felicitaciones!")
                .requiredVariables(List.of())
                .fallbackValues(Map.of())
                .variableTypes(Map.of())
                .status(TemplateStatus.APROBADA)
                .updatedByAdminId("admin-1")
                .updatedAt(now)
                .build();

        NotificationTemplate tplDesafio = NotificationTemplate.builder()
                .templateId(TPL_DESAFIO)
                .eventType(DESAFIO_NUEVO)
                .version(1)
                .titleTemplate("Desafío disponible")
                .bodyTemplate("Resuelve el desafío ahora.")
                .requiredVariables(List.of())
                .fallbackValues(Map.of())
                .variableTypes(Map.of())
                .status(TemplateStatus.APROBADA)
                .updatedByAdminId("admin-1")
                .updatedAt(now)
                .build();

        approvedTemplates.put(CURSO_NUEVO, tplCurso);
        approvedTemplates.put(RANKING_P10_ALERTA, tplP10);
        approvedTemplates.put(DESAFIO_NUEVO, tplDesafio);
    }

    @Test
    @DisplayName("Active Trigger Path: verifies trigger -> template -> channel and payload integrity")
    void activeTriggerRoutesToConfiguredTemplateChannelAndGeneratesNotification() {
        UUID eventId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        Map<String, Object> payload = Map.of(
                "student_id", studentId.toString(),
                "course_id", "COURSE-123",
                "course_name", "Arquitectura de Software"
        );

        EventEnvelope<Map<String, Object>> envelope = new EventEnvelope<>(
                eventId, CURSO_NUEVO, 1, Instant.now(), "tema-cursos", Organizations.ORG_A, payload
        );

        Acknowledgment ack = mock(Acknowledgment.class);

        // When
        notificationService.processEvent(envelope, ack, ALLOWED_EVENT_TYPES);

        // Then: Acknowledged, notification persisted and dispatched to IN_APP channel
        verify(ack).acknowledge();
        assertEquals(1, savedNotifications.size(), "One notification must be generated for the active trigger");
        Notification notification = savedNotifications.get(0);

        assertEquals(studentId, notification.getRecipientId());
        assertEquals(CURSO_NUEVO, notification.getEventType());
        assertEquals("Nuevo Curso: Arquitectura de Software", notification.getTitle());
        assertEquals("El curso COURSE-123 ha sido publicado.", notification.getBody());

        // ROUTE-TEST-04: InApp channel receives the notification
        verify(inAppChannel).send(notification);
        verify(processedEventGuard).claim(any(), any());

        // ROUTE-TEST-05: Payload preserved in notification metadata
        assertNotNull(notification.getMetadata());
        assertTrue(notification.getMetadata().contains("COURSE-123"));
        assertTrue(notification.getMetadata().contains("Arquitectura de Software"));

        // No skip logs emitted for active trigger
        assertTrue(skipLogAppender.list.isEmpty());
    }

    @Test
    @DisplayName("Inactive Trigger Path: silent discard, no template invocation, no notification, skip logged")
    void inactiveTriggerIsSilentlyDiscardedWithoutError() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        Map<String, Object> payload = Map.of("student_id", studentId.toString());

        EventEnvelope<Map<String, Object>> envelope = new EventEnvelope<>(
                eventId, RANKING_P10_ALERTA, 1, Instant.now(), "tema-ranking", Organizations.ORG_A, payload
        );

        Acknowledgment ack = mock(Acknowledgment.class);

        // When
        notificationService.processEvent(envelope, ack, ALLOWED_EVENT_TYPES);

        // Then: Acknowledged normally (no retryable exception), 0 notifications
        verify(ack).acknowledge();
        assertEquals(0, savedNotifications.size(), "Inactive trigger must produce no notifications");
        verify(inAppChannel, never()).send(any());
        verify(notificationRepository, never()).save(any());
        verify(processedEventGuard, never()).claim(any(), any());

        // ROUTE-TEST-11 & 12: Structured skip log emitted with TRIGGER_INACTIVE
        assertEquals(1, skipLogAppender.list.size());
        ILoggingEvent logEvent = skipLogAppender.list.get(0);
        assertEquals(Level.WARN, logEvent.getLevel());

        JsonNode logJson = objectMapper.readTree(logEvent.getFormattedMessage());
        assertEquals("TRIGGER_INACTIVE", logJson.get("reason").asText());
        assertEquals(eventId.toString(), logJson.get("event_id").asText());
        assertEquals(RANKING_P10_ALERTA, logJson.get("event_type").asText());
        assertEquals("tema-ranking", logJson.get("producer").asText());
        assertFalse(logJson.has("payload"), "Skip log must not leak payload data");
    }

    @Test
    @DisplayName("Unknown Trigger Path: silent discard, no template invocation, no notification, skip logged")
    void unknownTriggerIsSilentlyDiscardedWithoutError() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        Map<String, Object> payload = Map.of("student_id", studentId.toString());

        EventEnvelope<Map<String, Object>> envelope = new EventEnvelope<>(
                eventId, EVENTO_DESCONOCIDO, 1, Instant.now(), "tema-experimental", Organizations.ORG_A, payload
        );

        Acknowledgment ack = mock(Acknowledgment.class);

        // When
        notificationService.processEvent(envelope, ack, ALLOWED_EVENT_TYPES);

        // Then: Acknowledged normally, 0 notifications generated
        verify(ack).acknowledge();
        assertEquals(0, savedNotifications.size(), "Unknown trigger must produce no notifications");
        verify(inAppChannel, never()).send(any());
        verify(notificationRepository, never()).save(any());
        verify(processedEventGuard, never()).claim(any(), any());

        // ROUTE-TEST-11: Skip log distinguishes TRIGGER_NOT_FOUND from TRIGGER_INACTIVE
        assertEquals(1, skipLogAppender.list.size());
        ILoggingEvent logEvent = skipLogAppender.list.get(0);
        assertEquals(Level.WARN, logEvent.getLevel());

        JsonNode logJson = objectMapper.readTree(logEvent.getFormattedMessage());
        assertEquals("TRIGGER_NOT_FOUND", logJson.get("reason").asText());
        assertEquals(eventId.toString(), logJson.get("event_id").asText());
        assertEquals(EVENTO_DESCONOCIDO, logJson.get("event_type").asText());
        assertEquals("tema-experimental", logJson.get("producer").asText());
    }

    @Test
    @DisplayName("Sequential Processing: skipped events do not interrupt or poison subsequent valid events")
    void skippedEventDoesNotInterruptFollowingValidEvents() {
        UUID studentId = UUID.randomUUID();
        Acknowledgment ack1 = mock(Acknowledgment.class);
        Acknowledgment ack2 = mock(Acknowledgment.class);

        EventEnvelope<Map<String, Object>> eventInactive = new EventEnvelope<>(
                UUID.randomUUID(), RANKING_P10_ALERTA, 1, Instant.now(), "tema-ranking",
                Organizations.ORG_A,
                Map.of("student_id", studentId.toString())
        );

        EventEnvelope<Map<String, Object>> eventActive = new EventEnvelope<>(
                UUID.randomUUID(), CURSO_NUEVO, 1, Instant.now(), "tema-cursos",
                Organizations.ORG_A,
                Map.of("student_id", studentId.toString(), "course_id", "CS-101", "course_name", "Intro CS")
        );

        // Process Event A (INACTIVE)
        notificationService.processEvent(eventInactive, ack1, ALLOWED_EVENT_TYPES);
        verify(ack1).acknowledge();
        assertEquals(0, savedNotifications.size());

        // Process Event B (ACTIVE)
        notificationService.processEvent(eventActive, ack2, ALLOWED_EVENT_TYPES);
        verify(ack2).acknowledge();
        assertEquals(1, savedNotifications.size());
        assertEquals("Nuevo Curso: Intro CS", savedNotifications.get(0).getTitle());
    }

    @Test
    @DisplayName("Mixed Event Sequence: 4 events consumed (2 ACTIVE, 1 INACTIVE, 1 UNKNOWN) -> 2 notifications, 2 skips")
    void representativeMixedEventSequenceProducesExactNotificationsAndSkips() {
        UUID studentId = UUID.randomUUID();

        // 1. CURSO_NUEVO -> ACTIVO
        EventEnvelope<Map<String, Object>> event1 = new EventEnvelope<>(
                UUID.randomUUID(), CURSO_NUEVO, 1, Instant.now(), "tema-cursos",
                Organizations.ORG_A,
                Map.of("student_id", studentId.toString(), "course_id", "C-1", "course_name", "Algoritmos")
        );

        // 2. RANKING_P10_ALERTA -> INACTIVO
        EventEnvelope<Map<String, Object>> event2 = new EventEnvelope<>(
                UUID.randomUUID(), RANKING_P10_ALERTA, 1, Instant.now(), "tema-ranking",
                Organizations.ORG_A,
                Map.of("student_id", studentId.toString())
        );

        // 3. EVENTO_DESCONOCIDO -> UNKNOWN
        EventEnvelope<Map<String, Object>> event3 = new EventEnvelope<>(
                UUID.randomUUID(), EVENTO_DESCONOCIDO, 1, Instant.now(), "tema-externo",
                Organizations.ORG_A,
                Map.of("student_id", studentId.toString())
        );

        // 4. DESAFIO_NUEVO -> ACTIVO
        EventEnvelope<Map<String, Object>> event4 = new EventEnvelope<>(
                UUID.randomUUID(), DESAFIO_NUEVO, 1, Instant.now(), "tema-desafios",
                Organizations.ORG_A,
                Map.of("student_id", studentId.toString())
        );

        Acknowledgment ack1 = mock(Acknowledgment.class);
        Acknowledgment ack2 = mock(Acknowledgment.class);
        Acknowledgment ack3 = mock(Acknowledgment.class);
        Acknowledgment ack4 = mock(Acknowledgment.class);

        // When
        notificationService.processEvent(event1, ack1, ALLOWED_EVENT_TYPES);
        notificationService.processEvent(event2, ack2, ALLOWED_EVENT_TYPES);
        notificationService.processEvent(event3, ack3, ALLOWED_EVENT_TYPES);
        notificationService.processEvent(event4, ack4, ALLOWED_EVENT_TYPES);

        // Then
        verify(ack1).acknowledge();
        verify(ack2).acknowledge();
        verify(ack3).acknowledge();
        verify(ack4).acknowledge();

        // Notifications generated: 2
        assertEquals(2, savedNotifications.size(), "Exact 2 notifications generated for the 2 active triggers");
        assertEquals(CURSO_NUEVO, savedNotifications.get(0).getEventType());
        assertEquals(DESAFIO_NUEVO, savedNotifications.get(1).getEventType());

        // Skips logged: 2
        assertEquals(2, skipLogAppender.list.size(), "Exact 2 skip logs emitted");
        assertTrue(skipLogAppender.list.get(0).getFormattedMessage().contains("TRIGGER_INACTIVE"));
        assertTrue(skipLogAppender.list.get(1).getFormattedMessage().contains("TRIGGER_NOT_FOUND"));
    }

    @Test
    @DisplayName("ROUTE-TEST-13: Genuine technical runtime failure is propagated and not masked as silent skip")
    void technicalFailurePropagatesAndIsNotMaskedAsSkip() {
        TriggerResolver failingResolver = mock(TriggerResolver.class);
        when(failingResolver.resolve(any())).thenThrow(new IllegalStateException("Cache backend corrupted"));

        TriggerGate gateWithFailure = new TriggerGate(failingResolver, triggerSkipLogger);

        NotificationService serviceWithFailingGate = new NotificationService(
                notificationRepository,
                processedEventGuard,
                inAppChannel,
                objectMapper,
                new SimpleMeterRegistry(),
                gateWithFailure,
                notificationComposer
        );

        EventEnvelope<Map<String, Object>> envelope = new EventEnvelope<>(
                UUID.randomUUID(), CURSO_NUEVO, 1, Instant.now(), "tema-cursos",
                Organizations.ORG_A,
                Map.of("student_id", UUID.randomUUID().toString())
        );

        Acknowledgment ack = mock(Acknowledgment.class);

        // When & Then: Exception thrown, ack NEVER called, no silent discard
        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                serviceWithFailingGate.processEvent(envelope, ack, ALLOWED_EVENT_TYPES)
        );

        assertEquals("Cache backend corrupted", ex.getMessage());
        verify(ack, never()).acknowledge();
        assertEquals(0, savedNotifications.size());
        assertTrue(skipLogAppender.list.isEmpty(), "No silent skip log should be emitted on technical failure");
    }

    @Test
    @DisplayName("ROUTE-TEST-03: Active trigger uses the configured template and not a hardcoded fallback")
    void activeTriggerHonorsConfiguredTemplateFromCatalog() {
        UUID eventId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();

        // Register a v2 template with custom wording
        NotificationTemplate tplCursoV2 = NotificationTemplate.builder()
                .templateId("TPL_CURSO_V2")
                .eventType(CURSO_NUEVO)
                .version(2)
                .titleTemplate("[V2] Curso Especial: {{course_name}}")
                .bodyTemplate("Contenido V2 del curso {{course_id}}.")
                .requiredVariables(List.of("course_id", "course_name"))
                .fallbackValues(Map.of())
                .variableTypes(Map.of())
                .status(TemplateStatus.APROBADA)
                .updatedByAdminId("admin-1")
                .updatedAt(Instant.now())
                .build();
        approvedTemplates.put(CURSO_NUEVO, tplCursoV2);

        // Reconfigure trigger in cache to point to TPL_CURSO_V2
        TriggerCatalogCacheEntry entryV2 = new TriggerCatalogCacheEntry(
                CURSO_NUEVO, "Nuevo curso", "TPL_CURSO_V2",
                TriggerStatus.ACTIVO, TriggerChannel.IN_APP, "admin-1", Instant.now()
        );
        triggerCache.refresh(List.of(entryV2));

        EventEnvelope<Map<String, Object>> envelope = new EventEnvelope<>(
                eventId, CURSO_NUEVO, 1, Instant.now(), "tema-cursos",
                Organizations.ORG_A,
                Map.of("student_id", studentId.toString(), "course_id", "CS-200", "course_name", "Estructuras de Datos")
        );

        Acknowledgment ack = mock(Acknowledgment.class);

        // When
        notificationService.processEvent(envelope, ack, ALLOWED_EVENT_TYPES);

        // Then
        verify(ack).acknowledge();
        assertEquals(1, savedNotifications.size());
        Notification notification = savedNotifications.get(0);
        assertEquals("[V2] Curso Especial: Estructuras de Datos", notification.getTitle());
        assertEquals("Contenido V2 del curso CS-200.", notification.getBody());
    }
}
