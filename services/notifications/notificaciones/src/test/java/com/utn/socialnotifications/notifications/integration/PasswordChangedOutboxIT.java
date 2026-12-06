package com.utn.socialnotifications.notifications.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.listener.UserLifecycleEventsListener;
import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.model.OutboxEvent;
import com.utn.socialnotifications.notifications.model.OutboxStatus;
import com.utn.socialnotifications.notifications.repository.NotificationRepository;
import com.utn.socialnotifications.notifications.repository.OutboxEventRepository;
import com.utn.socialnotifications.notifications.repository.ProcessedEventRepository;
import com.utn.socialnotifications.notifications.service.PasswordChangedEventHandler;
import com.utn.socialnotifications.notifications.service.StudentProfileProjectionService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.transaction.annotation.Transactional;

/**
 * End-to-end integration test for password changed event processing and outbox persistence.
 */
@SpringBootTest
@Transactional
@DisplayName("T12 — Password Changed Event & Outbox End-to-End Integration Test")
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
class PasswordChangedOutboxIT {

    private final ObjectMapper objectMapper;
    private final NotificationRepository notificationRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final ProcessedEventRepository processedEventRepository;
    private final PasswordChangedEventHandler passwordChangedEventHandler;
    private final StudentProfileProjectionService studentProfileProjectionService;

    private UserLifecycleEventsListener listener;

    @Autowired
    PasswordChangedOutboxIT(final ObjectMapper mapper,
                            final NotificationRepository notificationRepo,
                            final OutboxEventRepository outboxRepo,
                            final ProcessedEventRepository processedRepo,
                            final PasswordChangedEventHandler handler,
                            final StudentProfileProjectionService projectionService) {
        this.objectMapper = mapper;
        this.notificationRepository = notificationRepo;
        this.outboxEventRepository = outboxRepo;
        this.processedEventRepository = processedRepo;
        this.passwordChangedEventHandler = handler;
        this.studentProfileProjectionService = projectionService;
    }

    @BeforeEach
    void setUp() {
        listener = new UserLifecycleEventsListener(
                objectMapper,
                processedEventRepository,
                passwordChangedEventHandler,
                studentProfileProjectionService,
                mock(com.utn.socialnotifications.notifications.terms.TermsNotificationService.class),
                mock(com.utn.socialnotifications.chat.directory.global.DirectoryPersonSync.class)
        );
    }

    @Test
    @DisplayName("GIVEN a valid PASSWORD-CHANGED event WHEN consumed THEN Notification, OutboxEvent, and ProcessedEvent are persisted in DB")
    void fullPipelinePersistsNotificationAndOutboxEventInDatabase() {
        UUID eventId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        String json = """
                {
                  "event_id": "%s",
                  "event_type": "PASSWORD-CHANGED",
                  "event_version": 1,
                  "timestamp": "2026-09-27T12:00:00.123Z",
                  "producer": "tema-01-users-service",
                  "organization_id": "0a000000-0000-4000-8000-00000000000a",
                  "payload": {
                    "user_id": "%s",
                    "changed_at": "2026-09-27T12:00:00.100Z",
                    "trigger": "USER_CHANGE"
                  }
                }
                """.formatted(eventId, studentId);

        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        listener.onUserEvent(json, acknowledgment);

        verify(acknowledgment).acknowledge();

        // 1. Verify ProcessedEvent in DB
        assertTrue(processedEventRepository.existsById(eventId),
                "EventId must be recorded in processed_events for idempotency");

        // 2. Verify Notification in DB
        List<Notification> notifications = notificationRepository.findAll();
        Notification notification = notifications.stream()
                .filter(n -> "PASSWORD_CHANGED".equals(n.getEventType()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Notification for PASSWORD_CHANGED not found in database"));

        assertEquals("PASSWORD_CHANGED", notification.getEventType());
        assertFalse(notification.isRead());
        assertNotNull(notification.getBody());
        assertTrue(notification.getBody().contains("2026"),
                "Notification body must contain the formatted date");

        // 3. Verify OutboxEvent in DB
        List<OutboxEvent> outboxEvents = outboxEventRepository.findAll();
        OutboxEvent outboxEvent = outboxEvents.stream()
                .filter(o -> studentId.equals(o.getAggregateId()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("OutboxEvent for studentId not found in database"));

        assertEquals("PASSWORD_CHANGED", outboxEvent.getEventType());
        assertEquals("user_security", outboxEvent.getAggregateType());
        assertEquals(studentId, outboxEvent.getAggregateId());
        assertEquals("notifications.events", outboxEvent.getDestinationTopic());
        assertEquals(OutboxStatus.PENDING, outboxEvent.getStatus());
        assertEquals(0, outboxEvent.getAttempts());
        assertEquals(notification.getEventId(), outboxEvent.getEventId(),
                "Notification and OutboxEvent must share the same eventId");
        assertTrue(outboxEvent.getPayload().contains("PASSWORD_CHANGED"));
        assertTrue(outboxEvent.getPayload().contains(studentId.toString()));
    }

    @Test
    @DisplayName("GIVEN a duplicate PASSWORD-CHANGED event WHEN consumed twice THEN no duplicate notification is created")
    void duplicateEventDeliveryIsIdempotentAndProducesNoDuplicates() {
        UUID eventId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        String json = """
                {
                  "event_id": "%s",
                  "event_type": "PASSWORD-CHANGED",
                  "event_version": 1,
                  "timestamp": "2026-09-27T12:00:00.123Z",
                  "producer": "tema-01-users-service",
                  "organization_id": "0a000000-0000-4000-8000-00000000000a",
                  "payload": {
                    "user_id": "%s",
                    "changed_at": "2026-09-27T12:00:00.100Z",
                    "trigger": "USER_CHANGE"
                  }
                }
                """.formatted(eventId, studentId);

        Acknowledgment ack1 = mock(Acknowledgment.class);
        Acknowledgment ack2 = mock(Acknowledgment.class);

        // First delivery
        listener.onUserEvent(json, ack1);
        verify(ack1).acknowledge();

        long initialNotificationsCount = notificationRepository.count();
        long initialOutboxCount = outboxEventRepository.count();

        // Second delivery of the exact same event
        listener.onUserEvent(json, ack2);
        verify(ack2).acknowledge();

        assertEquals(initialNotificationsCount, notificationRepository.count(),
                "No duplicate notifications should be saved on redelivery");
        assertEquals(initialOutboxCount, outboxEventRepository.count(),
                "No duplicate outbox events should be saved on redelivery");
    }
}
