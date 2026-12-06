package com.utn.socialnotifications.notifications.benchmark;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import com.utn.socialnotifications.notifications.stream.NotificationStreamDispatcher;
import com.utn.socialnotifications.notifications.stream.NotificationStreamEvent;
import com.utn.socialnotifications.notifications.stream.NotificationStreamEventType;
import com.utn.socialnotifications.notifications.stream.NotificationStreamListener;
import com.utn.socialnotifications.notifications.stream.NotificationStreamRegistry;
import com.utn.socialnotifications.notifications.stream.RedisNotificationFanout;
import com.utn.socialnotifications.notifications.stream.UserNotificationStreamSignal;
import com.utn.socialnotifications.notifications.websocket.NotificationWebSocketPublisher;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ChatNotificationRealtimeLatencyBenchmarkTest {

    private static final long SLA_MILLIS = 300L;

    @Test
    void committedNotificationIsDispatchedBelowVisualSla() {
        NotificationStreamListener listener = new NotificationStreamListener(
                new NotificationStreamDispatcher(
                        mock(NotificationStreamRegistry.class),
                        mock(NotificationWebSocketPublisher.class),
                        mock(RedisNotificationFanout.class)));
        NotificationStreamEvent event = new NotificationStreamEvent(
                NotificationStreamEventType.NOTIFICATION_RECEIVED, Instant.now(), 1L, null);
        UserNotificationStreamSignal signal = new UserNotificationStreamSignal(Organizations.ORG_A, UUID.randomUUID(), event);

        long start = System.nanoTime();
        listener.onCommitted(signal);
        long elapsedMillis = (System.nanoTime() - start) / 1_000_000L;

        assertTrue(elapsedMillis < SLA_MILLIS,
                () -> "Realtime dispatch took " + elapsedMillis + "ms, expected < " + SLA_MILLIS + "ms");
    }
}
