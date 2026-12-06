package com.utn.socialnotifications.notifications.dto;

import java.util.Locale;
import java.util.UUID;

/**
 * In-app notification DTO generated from an approved chat message event.
 *
 * @param notificationId notification identifier.
 * @param recipientId recipient user identifier.
 * @param senderId sender user identifier.
 * @param messageId chat message identifier.
 * @param channelId chat channel or room identifier.
 * @param notificationType notification type.
 * @param channelType group or direct channel, when the event carried one.
 * @param authorName sender display name, when the event carried one.
 * @param courseId course of the room, when the event carried one.
 */
@SuppressWarnings("PMD.CommentSize")
public record ChatMessageNotificationDto(
        UUID notificationId,
        UUID recipientId,
        UUID senderId,
        UUID messageId,
        UUID channelId,
        String notificationType,
        String channelType,
        String authorName,
        UUID courseId
) {

    /**
     * Whether the message was written in a group room rather than a direct one.
     *
     * @return true for a course group.
     */
    public boolean isGroup() {
        if (channelType == null) {
            return false;
        }
        final String value = channelType.trim().toUpperCase(Locale.ROOT);
        return "COURSE_GROUP".equals(value) || "GROUP".equals(value);
    }

    /**
     * Page the bell row opens. The webapp routes {@code /chat/{id}} to a direct conversation, so a group
     * message links to its course room; an event without the course (sent before the field existed) keeps
     * the channel path.
     *
     * @return path of the room.
     */
    public String targetPath() {
        if (isGroup() && courseId != null) {
            return "/chat/courses/" + courseId;
        }
        return "/chat/" + channelId;
    }
}
