package com.utn.socialnotifications.notifications.stream;

import com.utn.socialnotifications.notifications.dto.UserNotificationDTO;
import java.time.Instant;

/**
 * Payload of one bell event on the server-sent stream.
 *
 * @param type kind of change.
 * @param occurredAt moment the change was committed.
 * @param unreadCount unread total for the user after the change.
 * @param notification affected item, or null when every item was marked read.
 * @param data optional structured payload for realtime clients.
 */
@SuppressWarnings("PMD.CommentSize")
public record NotificationStreamEvent(
        NotificationStreamEventType type,
        Instant occurredAt,
        long unreadCount,
        UserNotificationDTO notification,
        Object data) {

    /**
     * Backward-compatible constructor for events without structured realtime data.
     *
     * @param eventType kind of change.
     * @param eventOccurredAt moment the change was committed.
     * @param eventUnreadCount unread total for the user after the change.
     * @param eventNotification affected item, or null when every item was marked read.
     */
    public NotificationStreamEvent(final NotificationStreamEventType eventType,
                                   final Instant eventOccurredAt,
                                   final long eventUnreadCount,
                                   final UserNotificationDTO eventNotification) {
        this(eventType, eventOccurredAt, eventUnreadCount, eventNotification, null);
    }
}
