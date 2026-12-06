package com.utn.socialnotifications.chat.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * Event payload emitted for each chat message recipient.
 *
 * <p>Wire names are {@code snake_case}, the platform contract. The
 * {@code @JsonProperty} names stay even if a process overrides the Jackson
 * naming strategy.</p>
 *
 * <p>It carries no text: the message is stored encrypted and its only consumer, the bell, says who
 * wrote and never what. The {@code body} field of earlier versions was removed.</p>
 *
 * @param messageId persisted message id.
 * @param roomId chat room id.
 * @param authorId sender id.
 * @param recipientId notification recipient id.
 * @param sentAt persisted timestamp.
 * @param status moderation status.
 * @param notificationType notification type requested by downstream consumers.
 * @param channelType persisted channel type, used to tell a group room from a direct one.
 * @param authorName display name of the sender, when the chat module already has it.
 * @param courseId course of the room, null for a staff or admin room; the bell of a group message links
 *                 to the course room with it. Added after the first version of the event, so consumers
 *                 must accept its absence.
 */
@SuppressWarnings("PMD.CommentSize")
public record ChatMessageEventPayload(
        @JsonProperty("message_id") UUID messageId,
        @JsonProperty("room_id") UUID roomId,
        @JsonProperty("author_id") UUID authorId,
        @JsonProperty("recipient_id") UUID recipientId,
        @JsonProperty("sent_at") Instant sentAt,
        @JsonProperty("status") String status,
        @JsonProperty("notification_type") String notificationType,
        @JsonProperty("channel_type") String channelType,
        @JsonProperty("author_name") String authorName,
        @JsonProperty("course_id") UUID courseId
) {
}
