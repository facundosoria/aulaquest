package com.utn.socialnotifications.notifications.stream;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;

import com.utn.socialnotifications.notifications.websocket.NotificationWebSocketPublisher;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

class NotificationStreamDispatcherTest {

    @Test
    void dispatchSendsLocallyToWebSocketAndToOtherNodes() {
        NotificationStreamRegistry registry = mock(NotificationStreamRegistry.class);
        NotificationWebSocketPublisher webSocket = mock(NotificationWebSocketPublisher.class);
        RedisNotificationFanout fanout = mock(RedisNotificationFanout.class);
        NotificationStreamDispatcher dispatcher = new NotificationStreamDispatcher(registry, webSocket, fanout);
        UUID userId = UUID.randomUUID();
        NotificationStreamEvent event = new NotificationStreamEvent(
                NotificationStreamEventType.NOTIFICATION_READ, Instant.parse("2026-09-27T00:00:00Z"), 0L, null);

        dispatcher.dispatch(Organizations.ORG_A, userId, event);

        InOrder order = inOrder(registry, webSocket, fanout);
        order.verify(registry).sendEvent(Organizations.ORG_A, userId, event);
        order.verify(webSocket).send(userId, event);
        order.verify(fanout).publish(Organizations.ORG_A, userId, event);
    }
}
