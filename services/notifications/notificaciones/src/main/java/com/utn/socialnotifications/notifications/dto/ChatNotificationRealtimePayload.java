package com.utn.socialnotifications.notifications.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * Structured realtime payload for chat notification WebSocket clients.
 *
 * @param notificationId persisted notification id.
 * @param recipientId recipient user id.
 * @param senderId sender user id.
 * @param messageId chat message id.
 * @param channelId chat room/channel id.
 * @param preview sanitized message preview.
 * @param targetUrl frontend deep link.
 * @param createdAt message timestamp.
 */
@SuppressWarnings("PMD.CommentSize")
public record ChatNotificationRealtimePayload(
        UUID notificationId,
        UUID recipientId,
        UUID senderId,
        UUID messageId,
        UUID channelId,
        String preview,
        String targetUrl,
        Instant createdAt
) {
}
