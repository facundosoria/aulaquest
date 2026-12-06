package com.utn.socialnotifications.chat.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Event payload emitted when a chat message is blocked by moderation.
 *
 * <p>Wire names are {@code snake_case}.</p>
 *
 * @param messageId persisted message id.
 * @param senderId sender id.
 * @param channelId chat room id.
 * @param courseId course id, if applicable.
 */
@SuppressWarnings("PMD.CommentSize")
public record ChatMessageBlockedEventPayload(
        @JsonProperty("message_id") UUID messageId,
        @JsonProperty("sender_id") UUID senderId,
        @JsonProperty("channel_id") UUID channelId,
        @JsonProperty("course_id") UUID courseId
) {
}
