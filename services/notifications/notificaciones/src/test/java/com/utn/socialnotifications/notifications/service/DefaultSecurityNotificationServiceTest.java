package com.utn.socialnotifications.notifications.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.channels.inapp.InAppChannel;
import com.utn.socialnotifications.notifications.dto.PasswordChangedEvent;
import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.model.OutboxEvent;
import com.utn.socialnotifications.notifications.model.OutboxStatus;
import com.utn.socialnotifications.notifications.repository.NotificationRepository;
import com.utn.socialnotifications.notifications.repository.OutboxEventRepository;
import com.utn.socialnotifications.notifications.templates.engine.NotificationTemplateEngine;
import com.utn.socialnotifications.notifications.templates.engine.RenderedNotification;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class DefaultSecurityNotificationServiceTest {

    private static final ZoneId ZONE_AR = ZoneId.of("America/Argentina/Buenos_Aires");
    private static final DateTimeFormatter DATE_FMT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(ZONE_AR);
    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("HH:mm").withZone(ZONE_AR);

    private NotificationRepository notificationRepository;
    private OutboxEventRepository outboxEventRepository;
    private InAppChannel inAppChannel;
    private DefaultSecurityNotificationService service;

    @BeforeEach
    void setUp() {
        NotificationTemplateEngine templateEngine = mock(NotificationTemplateEngine.class);
        when(templateEngine.render(any(), any())).thenAnswer(invocation -> {
            Map<?, ?> variables = invocation.getArgument(1);
            String body = "Seguridad: tu contraseña fue modificada el "
                    + variables.get("date") + " a las " + variables.get("time") + ".";
            return RenderedNotification.success("PASSWORD_CHANGED", "TPL_PASSWORD_CHANGED", 1,
                    "Contraseña modificada", body);
        });
        notificationRepository = mock(NotificationRepository.class);
        outboxEventRepository = mock(OutboxEventRepository.class);
        inAppChannel = mock(InAppChannel.class);
        ObjectMapper mapper = new ObjectMapper();
        mapper.findAndRegisterModules();

        service = new DefaultSecurityNotificationService(
                templateEngine,
                notificationRepository,
                outboxEventRepository,
                inAppChannel,
                mapper
        );
    }

    @Test
    void persistsNotificationAndOutboxEventAtomically() {
        UUID studentId = UUID.randomUUID();
        Instant changedAt = Instant.parse("2026-09-26T15:30:00Z");
        PasswordChangedEvent event = new PasswordChangedEvent(studentId, Organizations.ORG_A, changedAt);

        service.processPasswordChange(event);

        verify(notificationRepository).save(any(Notification.class));
        verify(outboxEventRepository).save(any(OutboxEvent.class));
        verify(inAppChannel).send(any(Notification.class));
    }

    @Test
    void notificationUsesChangedAtDateNotProcessingTime() {
        UUID studentId = UUID.randomUUID();
        Instant changedAt = Instant.parse("2026-01-15T10:45:00Z");
        PasswordChangedEvent event = new PasswordChangedEvent(studentId, Organizations.ORG_A, changedAt);

        String expectedDate = DATE_FMT.format(changedAt);
        String expectedTime = TIME_FMT.format(changedAt);

        service.processPasswordChange(event);

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(captor.capture());
        Notification saved = captor.getValue();

        assertTrue(saved.getBody().contains(expectedDate),
                "Message should contain event date " + expectedDate);
        assertTrue(saved.getBody().contains(expectedTime),
                "Message should contain event time " + expectedTime);
    }

    @Test
    void notificationEventTypeIsPasswordChanged() {
        UUID studentId = UUID.randomUUID();
        Instant changedAt = Instant.parse("2026-09-26T15:30:00Z");
        PasswordChangedEvent event = new PasswordChangedEvent(studentId, Organizations.ORG_A, changedAt);

        service.processPasswordChange(event);

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(captor.capture());
        assertEquals("PASSWORD_CHANGED", captor.getValue().getEventType());
    }

    @Test
    void outboxEventCreatedWithPendingStatus() {
        UUID studentId = UUID.randomUUID();
        Instant changedAt = Instant.parse("2026-09-26T15:30:00Z");
        PasswordChangedEvent event = new PasswordChangedEvent(studentId, Organizations.ORG_A, changedAt);

        service.processPasswordChange(event);

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(captor.capture());
        OutboxEvent saved = captor.getValue();

        assertEquals(OutboxStatus.PENDING, saved.getStatus());
        assertEquals("PASSWORD_CHANGED", saved.getEventType());
        assertEquals("user_security", saved.getAggregateType());
        assertEquals("notifications.events", saved.getDestinationTopic());
        assertEquals(studentId, saved.getAggregateId());
        assertEquals(0, saved.getAttempts());
        assertNull(saved.getPublishedAt());
        assertNotNull(saved.getPayload());
    }

    @Test
    void outboxPayloadContainsSerializedEventEnvelope() {
        UUID studentId = UUID.randomUUID();
        Instant changedAt = Instant.parse("2026-09-26T15:30:00Z");
        PasswordChangedEvent event = new PasswordChangedEvent(studentId, Organizations.ORG_A, changedAt);

        service.processPasswordChange(event);

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(captor.capture());
        String payload = captor.getValue().getPayload();

        assertTrue(payload.contains("PASSWORD_CHANGED"),
                "Payload should contain event type");
        assertTrue(payload.contains(studentId.toString()),
                "Payload should contain student id");
        assertTrue(payload.contains("tema-11-social-notifications"),
                "Payload should contain producer");
    }

    @Test
    void notificationAndOutboxShareSameEventId() {
        UUID studentId = UUID.randomUUID();
        Instant changedAt = Instant.parse("2026-09-26T15:30:00Z");
        PasswordChangedEvent event = new PasswordChangedEvent(studentId, Organizations.ORG_A, changedAt);

        service.processPasswordChange(event);

        ArgumentCaptor<Notification> notifCaptor = ArgumentCaptor.forClass(Notification.class);
        ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(notificationRepository).save(notifCaptor.capture());
        verify(outboxEventRepository).save(outboxCaptor.capture());

        assertEquals(notifCaptor.getValue().getEventId(), outboxCaptor.getValue().getEventId(),
                "Notification and OutboxEvent must share the same eventId for traceability");
    }

    @Test
    void noOutboxEventSavedWhenNotificationPersistenceFails() {
        UUID studentId = UUID.randomUUID();
        Instant changedAt = Instant.parse("2026-09-26T15:30:00Z");
        PasswordChangedEvent event = new PasswordChangedEvent(studentId, Organizations.ORG_A, changedAt);

        doThrow(new RuntimeException("DB failure"))
                .when(notificationRepository).save(any(Notification.class));

        assertThrows(RuntimeException.class, () -> service.processPasswordChange(event));

        verify(outboxEventRepository, never()).save(any(OutboxEvent.class));
    }

    @Test
    void rejectsNullEvent() {
        assertThrows(IllegalArgumentException.class, () -> service.processPasswordChange(null));
        verify(notificationRepository, never()).save(any(Notification.class));
        verify(outboxEventRepository, never()).save(any(OutboxEvent.class));
    }
}
