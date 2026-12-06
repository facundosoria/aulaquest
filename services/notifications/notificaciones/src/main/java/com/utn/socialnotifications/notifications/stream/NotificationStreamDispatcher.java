package com.utn.socialnotifications.notifications.stream;

import com.utn.socialnotifications.notifications.websocket.NotificationWebSocketPublisher;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Dispatches stream events to local SSE, local WebSocket, and Redis fanout.
 */
@Component
public class NotificationStreamDispatcher {

    /** Open SSE connections that receive the event. */
    private final NotificationStreamRegistry registry;

    /** WebSocket user-queue publisher. */
    private final NotificationWebSocketPublisher webSocketPublisher;

    /** Redis fanout for other nodes. */
    private final RedisNotificationFanout redisFanout;

    /**
     * Creates the dispatcher.
     *
     * @param streamRegistry open SSE connections.
     * @param publisher open WebSocket connections.
     * @param fanout Redis fanout.
     */
    public NotificationStreamDispatcher(final NotificationStreamRegistry streamRegistry,
                                        final NotificationWebSocketPublisher publisher,
                                        final RedisNotificationFanout fanout) {
        this.registry = streamRegistry;
        this.webSocketPublisher = publisher;
        this.redisFanout = fanout;
    }

    /**
     * Dispatches one event locally and fans it out to other nodes.
     *
     * @param organizationId event organization.
     * @param userId recipient user identifier.
     * @param event realtime stream event to deliver.
     */
    public void dispatch(final UUID organizationId, final UUID userId, final NotificationStreamEvent event) {
        registry.sendEvent(organizationId, userId, event);
        webSocketPublisher.send(userId, event);
        redisFanout.publish(organizationId, userId, event);
    }
}
