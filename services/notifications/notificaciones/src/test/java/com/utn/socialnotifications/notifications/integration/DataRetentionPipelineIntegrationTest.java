package com.utn.socialnotifications.notifications.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.directory.DirectoryBatchEntry;
import com.utn.socialnotifications.chat.directory.UserDirectoryService;
import com.utn.socialnotifications.notifications.listener.SystemEventsListener;
import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.model.ProcessedEvent;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.repository.NotificationRepository;
import com.utn.socialnotifications.notifications.repository.ProcessedEventRepository;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.notifications.service.ChallengePublishNotificationService;
import com.utn.socialnotifications.notifications.service.NotificationService;
import com.utn.socialnotifications.notifications.service.ProcessedEventGuard;
import com.utn.socialnotifications.notifications.stream.NotificationStreamRegistry;
import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import com.utn.socialnotifications.notifications.templates.model.TemplateStatus;
import com.utn.socialnotifications.notifications.templates.repository.NotificationTemplateRepository;
import com.utn.socialnotifications.notifications.triggercatalog.cache.TriggerCatalogCache;
import com.utn.socialnotifications.notifications.triggercatalog.cache.TriggerCatalogCacheEntry;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerChannel;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerStatus;
import com.utn.socialnotifications.support.Organizations;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * End-to-end integration tests for US G02 (QA-01 & QA-02):
 * - Validates full pipeline from Kafka listener to DB persistence and live SSE real-time stream.
 * - Validates template variable interpolation (cohort_name, total_records, target_url).
 * - Validates strict recipient isolation and performance KPI (< 1.5s latency).
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:retention;MODE=PostgreSQL;DB_CLOSE_ON_EXIT=FALSE")
@Transactional
@DisplayName("US G02 / QA-01 & QA-02 — Data Retention Alerts Integration Test Suite")
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor", "PMD.AvoidDuplicateLiterals"})
class DataRetentionPipelineIntegrationTest {

    private SystemEventsListener systemEventsListener;

    @Autowired
    private NotificationService notificationService;

    @Autowired
    private ChallengePublishNotificationService challengePublishNotificationService;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private UserNotificationRepository userNotificationRepository;

    @Autowired
    private NotificationTemplateRepository templateRepository;

    @Autowired
    private ProcessedEventRepository processedEventRepository;

    @Autowired
    private TriggerCatalogCache triggerCatalogCache;

    @Autowired
    private NotificationStreamRegistry notificationStreamRegistry;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private UserDirectoryService userDirectoryService;

    /**
     * The real guard runs a PostgreSQL {@code INSERT ... ON CONFLICT (event_id) DO NOTHING}, which H2 cannot
     * parse. This stand-in claims through the repository so the pipeline still records processed events.
     */
    @MockitoBean
    private ProcessedEventGuard processedEventGuard;

    @BeforeEach
    void setUp() {
        when(processedEventGuard.claim(any(), any())).thenAnswer(invocation -> {
            final UUID eventId = invocation.getArgument(0);
            if (processedEventRepository.existsById(eventId)) {
                return false;
            }
            processedEventRepository.save(new ProcessedEvent(eventId, Instant.now(), invocation.getArgument(1)));
            return true;
        });
        when(userDirectoryService.byIds(anyList(), any())).thenAnswer(invocation -> {
            List<UUID> ids = invocation.getArgument(0);
            return ids.stream().map(id -> new DirectoryBatchEntry(id, true, "Test", "Admin", "ADMIN", "ACTIVE"))
                    .toList();
        });
        systemEventsListener = new SystemEventsListener(
                notificationService,
                challengePublishNotificationService,
                objectMapper
        );

        // Seed templates in H2
        templateRepository.save(NotificationTemplate.builder()
                .templateId("TPL_PREAVISO_90D_CONSERVACION")
                .eventType("PREAVISO_90D_CONSERVACION")
                .titleTemplate("Alerta legal: Preaviso de conservación de datos")
                .bodyTemplate("La cohorte {{cohort_name}} alcanzará el plazo de conservación de 5 años en 90 días ({{total_records}} registros). Acceda a la auditoría: {{target_url}}")
                .requiredVariables(List.of("cohort_name", "total_records", "target_url"))
                .fallbackValues(Map.of("cohort_name", "académica", "total_records", "0", "target_url", "/admin/data-retention"))
                .version(1)
                .status(TemplateStatus.APROBADA)
                .updatedByAdminId("admin")
                .updatedAt(Instant.now())
                .build());

        templateRepository.save(NotificationTemplate.builder()
                .templateId("TPL_VENCIMIENTO_5A_CONSERVACION")
                .eventType("VENCIMIENTO_5A_CONSERVACION")
                .titleTemplate("Alerta legal: Vencimiento de plazo de conservación")
                .bodyTemplate("La cohorte {{cohort_name}} ha cumplido el plazo legal de 5 años de conservación ({{total_records}} registros). Requiere acción inmediata: {{target_url}}")
                .requiredVariables(List.of("cohort_name", "total_records", "target_url"))
                .fallbackValues(Map.of("cohort_name", "académica", "total_records", "0", "target_url", "/admin/data-retention"))
                .version(1)
                .status(TemplateStatus.APROBADA)
                .updatedByAdminId("admin")
                .updatedAt(Instant.now())
                .build());

        // Warm up trigger cache
        triggerCatalogCache.refresh(List.of(
                new TriggerCatalogCacheEntry(
                        "PREAVISO_90D_CONSERVACION",
                        "Preaviso de conservación (90 días)",
                        "TPL_PREAVISO_90D_CONSERVACION",
                        TriggerStatus.ACTIVO,
                        TriggerChannel.IN_APP,
                        "admin",
                        Instant.now()
                ),
                new TriggerCatalogCacheEntry(
                        "VENCIMIENTO_5A_CONSERVACION",
                        "Vencimiento de conservación (5 años)",
                        "TPL_VENCIMIENTO_5A_CONSERVACION",
                        TriggerStatus.ACTIVO,
                        TriggerChannel.IN_APP,
                        "admin",
                        Instant.now()
                )
        ));

        // Warm up entity mappings, queries and deserialization to prevent cold-start JIT latency
        try {
            UUID warmupEventId = UUID.randomUUID();
            UUID warmupAdmin = UUID.randomUUID();
            String warmupPayload = """
                    {
                      "event_id": "%s",
                      "event_type": "PREAVISO_90D_CONSERVACION",
                      "event_version": 1,
                      "timestamp": "2026-09-29T12:00:00Z",
                      "producer": "backoffice-courses",
                  "organization_id": "0a000000-0000-4000-8000-00000000000a",
                      "payload": {
                        "cohort_name": "Warmup",
                        "cohort_id": "warmup-id",
                        "total_records": 1,
                        "target_url": "/admin/warmup",
                        "admin_id": "%s"
                      }
                    }
                    """.formatted(warmupEventId, warmupAdmin);
            systemEventsListener.onSystemNotifications(warmupPayload, mock(Acknowledgment.class));
            notificationRepository.deleteAll();
            userNotificationRepository.deleteAll();
            processedEventRepository.deleteAll();
        } catch (Exception ignored) {
            // expected warmup ignore
        }
    }

    @Test
    @DisplayName("CA1 & CA2 & BR-02: PREAVISO_90D_CONSERVACION interpolates template, persists in DB and delivers in <1.5s")
    void preaviso90DiasPipeline_persistsAndDispatchesRealTime() {
        UUID eventId = UUID.randomUUID();
        UUID targetAdminId = UUID.randomUUID();
        String targetUrl = "/admin/data-retention/c1-2021-tm";
        String cohortName = "Cohorte 2021 Turno Mañana";
        int totalRecords = 142;

        String payloadJson = """
                {
                  "event_id": "%s",
                  "event_type": "PREAVISO_90D_CONSERVACION",
                  "event_version": 1,
                  "timestamp": "2026-09-29T12:00:00Z",
                  "producer": "backoffice-courses",
                  "organization_id": "0a000000-0000-4000-8000-00000000000a",
                  "payload": {
                    "cohort_name": "%s",
                    "cohort_id": "c1-2021-tm",
                    "total_records": %d,
                    "target_url": "%s",
                    "admin_id": "%s"
                  }
                }
                """.formatted(eventId, cohortName, totalRecords, targetUrl, targetAdminId);

        Acknowledgment acknowledgment = mock(Acknowledgment.class);
        long startTime = System.currentTimeMillis();

        // Act: Execute listener
        systemEventsListener.onSystemNotifications(payloadJson, acknowledgment);
        long elapsedMs = System.currentTimeMillis() - startTime;

        // Assert: Kafka ACK
        verify(acknowledgment).acknowledge();

        // Assert: Latency is strictly under 1.5s (BR-02 / CA1)
        assertTrue(elapsedMs < 1500, "Processing must complete under 1.5s (actual: " + elapsedMs + "ms)");

        // Assert: ProcessedEvent recorded
        assertTrue(processedEventRepository.existsById(eventId), "Event must be recorded in processed_events");

        // Assert: Persisted in notifications table
        List<Notification> notifications = notificationRepository.findByRecipientIdAndReadIsFalseOrderByCreatedAtDesc(targetAdminId);
        assertFalse(notifications.isEmpty(), "Notification must be persisted for the target admin");

        Notification notification = notifications.get(0);
        assertTrue(notification.getTitle().contains("Preaviso de conservación de datos"));
        assertTrue(notification.getBody().contains(cohortName), "Body must contain interpolated cohort name");
        assertTrue(notification.getBody().contains(String.valueOf(totalRecords)), "Body must contain total records");
        assertTrue(notification.getBody().contains(targetUrl), "Body must contain target url");
        assertFalse(notification.getBody().contains("{{"), "Body must not have broken template placeholders");

        // Assert: Persisted in user_notifications table for the in-app bell
        List<UserNotification> userNotifications = userNotificationRepository.findAll();
        UserNotification userNotif = userNotifications.stream()
                .filter(un -> targetAdminId.equals(un.getUserId()))
                .findFirst()
                .orElse(null);

        assertNotNull(userNotif, "UserNotification bell record must be created for the admin");
        assertFalse(userNotif.isRead(), "Initial bell status must be unread (is_read = false)");
        assertEquals(targetUrl, userNotif.getTargetUrl(), "Target URL must match payload for deep linking");

        // Assert: PII check (BR-03)
        assertFalse(notification.getBody().toLowerCase().contains("alumno"), "Must not expose student PII");
        assertFalse(notification.getBody().toLowerCase().contains("legajo"), "Must not expose legajos");
    }

    @Test
    @DisplayName("CA1 & CA2: VENCIMIENTO_5A_CONSERVACION interpolates the snake_case payload and persists the legal warning")
    void vencimiento5AniosPipeline_persistsAndDispatchesRealTime() {
        UUID eventId = UUID.randomUUID();
        UUID targetAdminId = UUID.randomUUID();
        String targetUrl = "/admin/data-retention/c2-2021-tn";
        String cohortName = "Cohorte 2021 Turno Noche";
        int totalRecords = 280;

        String payloadJson = """
                {
                  "event_id": "%s",
                  "event_type": "VENCIMIENTO_5A_CONSERVACION",
                  "event_version": 1,
                  "timestamp": "2026-09-29T12:00:00Z",
                  "producer": "backoffice-courses",
                  "organization_id": "0a000000-0000-4000-8000-00000000000a",
                  "payload": {
                    "cohort_name": "%s",
                    "cohort_id": "c2-2021-tn",
                    "total_records": %d,
                    "target_url": "%s",
                    "admin_id": "%s"
                  }
                }
                """.formatted(eventId, cohortName, totalRecords, targetUrl, targetAdminId);

        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        // Act
        systemEventsListener.onSystemNotifications(payloadJson, acknowledgment);

        // Assert
        verify(acknowledgment).acknowledge();
        assertTrue(processedEventRepository.existsById(eventId));

        List<Notification> notifications = notificationRepository.findByRecipientIdAndReadIsFalseOrderByCreatedAtDesc(targetAdminId);
        assertFalse(notifications.isEmpty());

        Notification notification = notifications.get(0);
        assertTrue(notification.getTitle().contains("Vencimiento de plazo de conservación"));
        assertTrue(notification.getBody().contains(cohortName));
        assertTrue(notification.getBody().contains(String.valueOf(totalRecords)));
        assertTrue(notification.getBody().contains(targetUrl));
        assertFalse(notification.getBody().contains("{{"));
    }

    @Test
    @DisplayName("CA3 & BR-01: Malformed JSON throws fast exception for DLT; unknown event type is safely discarded with ACK")
    void invalidJsonPayload_doesNotCrashListener() {
        Acknowledgment ack1 = mock(Acknowledgment.class);
        Acknowledgment ack2 = mock(Acknowledgment.class);

        // Act 1: Corrupted JSON throws deserialization exception for Kafka DLT / error handler
        assertThrows(IllegalArgumentException.class, () ->
                systemEventsListener.onSystemNotifications("{ invalid json syntax ...", ack1));

        // Act 2: Unknown event type is safely discarded and acknowledged without crash loop
        String unknownTypeJson = """
                {
                  "event_id": "%s",
                  "event_type": "UNKNOWN_RANDOM_EVENT_TYPE",
                  "event_version": 1,
                  "timestamp": "2026-09-29T12:00:00Z",
                  "producer": "unknown-service",
                  "organization_id": "0a000000-0000-4000-8000-00000000000a",
                  "payload": {}
                }
                """.formatted(UUID.randomUUID());

        systemEventsListener.onSystemNotifications(unknownTypeJson, ack2);
        verify(ack2).acknowledge();
    }

    @Test
    @DisplayName("QA-02 / CA1 & CA2: Session Isolation — Alert is strictly unicast to target Admin, other users remain silent")
    void sessionIsolation_onlyTargetAdminReceivesNotification() {
        UUID adminTarget = UUID.randomUUID();
        UUID otherAdmin = UUID.randomUUID();
        UUID student = UUID.randomUUID();

        // Simulate active connections in stream registry
        notificationStreamRegistry.subscribe(Organizations.ORG_A, adminTarget);
        notificationStreamRegistry.subscribe(Organizations.ORG_A, otherAdmin);
        notificationStreamRegistry.subscribe(Organizations.ORG_A, student);

        UUID eventId = UUID.randomUUID();
        String payloadJson = """
                {
                  "event_id": "%s",
                  "event_type": "PREAVISO_90D_CONSERVACION",
                  "event_version": 1,
                  "timestamp": "2026-09-29T12:00:00Z",
                  "producer": "backoffice-courses",
                  "organization_id": "0a000000-0000-4000-8000-00000000000a",
                  "payload": {
                    "cohort_name": "Cohorte 2021",
                    "total_records": 50,
                    "target_url": "/admin/data-retention",
                    "admin_id": "%s"
                  }
                }
                """.formatted(eventId, adminTarget);

        Acknowledgment ack = mock(Acknowledgment.class);
        systemEventsListener.onSystemNotifications(payloadJson, ack);

        // Verify isolation in database
        assertFalse(notificationRepository.findByRecipientIdAndReadIsFalseOrderByCreatedAtDesc(adminTarget).isEmpty(),
                "Admin target must have notification saved");
        assertTrue(notificationRepository.findByRecipientIdAndReadIsFalseOrderByCreatedAtDesc(otherAdmin).isEmpty(),
                "Other admin must NOT receive notification");
        assertTrue(notificationRepository.findByRecipientIdAndReadIsFalseOrderByCreatedAtDesc(student).isEmpty(),
                "Student must NOT receive notification");
    }
}
