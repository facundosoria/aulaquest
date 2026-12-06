package com.utn.socialnotifications.notifications.digest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.notifications.NotificationFixtures;
import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.model.NotificationContent;
import com.utn.socialnotifications.notifications.repository.NotificationRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class NotificationDigestServiceTest {

    private NotificationRepository repository;
    private NotificationDigestService service;
    private final UUID recipientId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        repository = mock(NotificationRepository.class);
        service = new NotificationDigestService(repository);
    }

    private Notification createNotification(String eventType, String title, String body, boolean read, Instant createdAt) {
        return NotificationFixtures.notification(
                UUID.randomUUID(),
                UUID.randomUUID(),
                eventType,
                recipientId,
                new NotificationContent(title, body, "{}"),
                read,
                createdAt
        );
    }

    @Test
    @DisplayName("Single notification produces a digest item with count 1 and original title")
    void singleNotificationReturnsCountOne() {
        Instant now = Instant.now();
        Notification notification = createNotification("CHALLENGE_PUBLISHED", "Nuevo Desafío", "Detalle del desafío", false, now);
        when(repository.findByRecipientIdOrderByCreatedAtDesc(recipientId)).thenReturn(List.of(notification));

        NotificationDigestResponse response = service.getDigest(recipientId, Duration.ofMinutes(30));

        assertNotNull(response);
        assertEquals(1, response.totalUnaggregatedCount());
        assertEquals(1, response.totalDigestCount());
        NotificationDigestItem item = response.items().get(0);
        assertEquals(1, item.count());
        assertEquals("CHALLENGE_PUBLISHED", item.eventType());
        assertEquals("Nuevo Desafío", item.title());
        assertEquals("Detalle del desafío", item.summary());
        assertFalse(item.read());
        assertEquals(now, item.latestCreatedAt());
        assertEquals(List.of(notification.getId()), item.notificationIds());
    }

    @Test
    @DisplayName("Multiple notifications of same event type within time window are consolidated")
    void multipleNotificationsSameTypeWithinWindowConsolidated() {
        Instant now = Instant.now();
        Notification n1 = createNotification("COMMUNITY_ANSWER_RECEIVED", "Respuesta 3", "Cuerpo 3", false, now);
        Notification n2 = createNotification("COMMUNITY_ANSWER_RECEIVED", "Respuesta 2", "Cuerpo 2", true, now.minusSeconds(300)); // 5 min ago
        Notification n3 = createNotification("COMMUNITY_ANSWER_RECEIVED", "Respuesta 1", "Cuerpo 1", true, now.minusSeconds(600)); // 10 min ago

        when(repository.findByRecipientIdOrderByCreatedAtDesc(recipientId)).thenReturn(List.of(n1, n2, n3));

        NotificationDigestResponse response = service.getDigest(recipientId, Duration.ofMinutes(30));

        assertEquals(3, response.totalUnaggregatedCount());
        assertEquals(1, response.totalDigestCount());
        NotificationDigestItem item = response.items().get(0);
        assertEquals(3, item.count());
        assertEquals("COMMUNITY_ANSWER_RECEIVED", item.eventType());
        assertEquals("3 avisos de COMMUNITY_ANSWER_RECEIVED", item.title());
        assertTrue(item.summary().contains("Respuesta 3"));
        assertFalse(item.read(), "If any notification is unread, consolidated digest is unread");
        assertEquals(now, item.latestCreatedAt());
        assertEquals(List.of(n1.getId(), n2.getId(), n3.getId()), item.notificationIds());
    }

    @Test
    @DisplayName("Notifications of same type outside window form separate groups")
    void notificationsOutsideWindowSeparate() {
        Instant now = Instant.now();
        Notification recent = createNotification("COMMUNITY_ANSWER_RECEIVED", "Reciente", "Cuerpo", true, now);
        Notification old = createNotification("COMMUNITY_ANSWER_RECEIVED", "Viejo", "Cuerpo", true, now.minus(Duration.ofHours(2)));

        when(repository.findByRecipientIdOrderByCreatedAtDesc(recipientId)).thenReturn(List.of(recent, old));

        NotificationDigestResponse response = service.getDigest(recipientId, Duration.ofMinutes(30));

        assertEquals(2, response.totalUnaggregatedCount());
        assertEquals(2, response.totalDigestCount());
        assertEquals(1, response.items().get(0).count());
        assertEquals(1, response.items().get(1).count());
    }

    @Test
    @DisplayName("Notifications of different event types are not merged together")
    void differentEventTypesSeparate() {
        Instant now = Instant.now();
        Notification n1 = createNotification("CHALLENGE_PUBLISHED", "Desafío", "Cuerpo", true, now);
        Notification n2 = createNotification("AI_GOVERNANCE_ALERT", "Alerta IA", "Cuerpo", true, now.minusSeconds(60));

        when(repository.findByRecipientIdOrderByCreatedAtDesc(recipientId)).thenReturn(List.of(n1, n2));

        NotificationDigestResponse response = service.getDigest(recipientId, Duration.ofMinutes(30));

        assertEquals(2, response.totalUnaggregatedCount());
        assertEquals(2, response.totalDigestCount());
        assertEquals("CHALLENGE_PUBLISHED", response.items().get(0).eventType());
        assertEquals("AI_GOVERNANCE_ALERT", response.items().get(1).eventType());
    }

    @Test
    @DisplayName("Empty or null list returns empty response with zeros")
    void emptyNotificationsReturnsZeros() {
        when(repository.findByRecipientIdOrderByCreatedAtDesc(recipientId)).thenReturn(Collections.emptyList());

        NotificationDigestResponse response = service.getDigest(recipientId, Duration.ofMinutes(30));

        assertNotNull(response);
        assertEquals(0, response.totalUnaggregatedCount());
        assertEquals(0, response.totalDigestCount());
        assertTrue(response.items().isEmpty());
    }

    @Test
    @DisplayName("All read notifications produce an aggregated digest marked as read")
    void allReadProducesReadDigest() {
        Instant now = Instant.now();
        Notification n1 = createNotification("EXPORT_READY", "Export 2", "Cuerpo", true, now);
        Notification n2 = createNotification("EXPORT_READY", "Export 1", "Cuerpo", true, now.minusSeconds(60));

        when(repository.findByRecipientIdOrderByCreatedAtDesc(recipientId)).thenReturn(List.of(n1, n2));

        NotificationDigestResponse response = service.getDigest(recipientId, Duration.ofMinutes(30));

        assertEquals(1, response.totalDigestCount());
        assertTrue(response.items().get(0).read());
    }
}
