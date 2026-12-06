package com.utn.socialnotifications.notifications.websocket;

import com.utn.socialnotifications.notifications.stream.NotificationStreamEvent;
import java.util.UUID;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

/**
 * Sends notification events to authenticated WebSocket user queues.
 */
@Service
public class NotificationWebSocketPublisher {

    /** User destination queue. */
    static final String DESTINATION = "/queue/notifications";

    /** STOMP messaging template. */
    private final SimpMessagingTemplate messagingTemplate;

    /**
     * Creates the publisher.
     *
     * @param template STOMP messaging template.
     */
    public NotificationWebSocketPublisher(final SimpMessagingTemplate template) {
        this.messagingTemplate = template;
    }

    /**
     * Sends one event to every active WebSocket session of the user on this node.
     *
     * @param userId recipient user id.
     * @param event realtime notification event.
     */
    public void send(final UUID userId, final NotificationStreamEvent event) {
        messagingTemplate.convertAndSendToUser(userId.toString(), DESTINATION, event);
    }
}
