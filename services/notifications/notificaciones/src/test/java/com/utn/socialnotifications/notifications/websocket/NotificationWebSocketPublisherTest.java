package com.utn.socialnotifications.notifications.websocket;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.utn.socialnotifications.notifications.stream.NotificationStreamEvent;
import com.utn.socialnotifications.notifications.stream.NotificationStreamEventType;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessagingTemplate;

class NotificationWebSocketPublisherTest {

    @Test
    void sendsToTheAuthenticatedUsersNotificationQueue() {
        SimpMessagingTemplate template = mock(SimpMessagingTemplate.class);
        NotificationWebSocketPublisher publisher = new NotificationWebSocketPublisher(template);
        UUID userId = UUID.randomUUID();
        NotificationStreamEvent event = new NotificationStreamEvent(
                NotificationStreamEventType.NOTIFICATION_RECEIVED, Instant.now(), 1L, null);

        publisher.send(userId, event);

        verify(template).convertAndSendToUser(userId.toString(), "/queue/notifications", event);
    }
}
