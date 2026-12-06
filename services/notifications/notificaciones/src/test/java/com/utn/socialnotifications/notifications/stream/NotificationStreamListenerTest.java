package com.utn.socialnotifications.notifications.stream;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.notifications.websocket.NotificationWebSocketPublisher;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NotificationStreamListenerTest {

    @Test
    void forwardsTheCommittedSignalToThatUsersStreams() {
        NotificationStreamRegistry registry = mock(NotificationStreamRegistry.class);
        NotificationWebSocketPublisher publisher = mock(NotificationWebSocketPublisher.class);
        RedisNotificationFanout fanout = mock(RedisNotificationFanout.class);
        NotificationStreamListener listener = new NotificationStreamListener(
                new NotificationStreamDispatcher(registry, publisher, fanout));
        UUID userId = UUID.randomUUID();
        NotificationStreamEvent event = new NotificationStreamEvent(
                NotificationStreamEventType.NOTIFICATION_READ, Instant.parse("2026-09-27T00:00:00Z"), 0L, null);

        listener.onCommitted(new UserNotificationStreamSignal(Organizations.ORG_A, userId, event));

        verify(registry).sendEvent(Organizations.ORG_A, userId, event);
        verify(publisher).send(userId, event);
        verify(fanout).publish(Organizations.ORG_A, userId, event);
    }

    @Test
    void keepsAChatMessageOffTheStreams() {
        NotificationStreamRegistry registry = mock(NotificationStreamRegistry.class);
        NotificationWebSocketPublisher publisher = mock(NotificationWebSocketPublisher.class);
        RedisNotificationFanout fanout = mock(RedisNotificationFanout.class);
        NotificationStreamListener listener = new NotificationStreamListener(
                new NotificationStreamDispatcher(registry, publisher, fanout));
        NotificationStreamEvent event = new NotificationStreamEvent(
                NotificationStreamEventType.NOTIFICATION_RECEIVED, Instant.parse("2026-11-04T00:00:00Z"), 2L, null);

        listener.onCommitted(new UserNotificationStreamSignal(Organizations.ORG_A, UUID.randomUUID(), event, false));

        verifyNoInteractions(registry, publisher, fanout);
    }
}
