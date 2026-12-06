package com.utn.socialnotifications.chat.broadcast;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Delivery result of one recipient.
 *
 * @param userId person written to.
 * @param courseId course context.
 * @param channelId direct room, or null when delivery failed before opening it.
 * @param messageId stored private message, or null.
 * @param status delivery result.
 * @param error failure detail, or null.
 */
@SuppressWarnings("PMD.CommentSize")
public record BroadcastRecipientResponse(
        @JsonProperty("user_id") UUID userId,
        @JsonProperty("course_id") UUID courseId,
        @JsonProperty("channel_id") UUID channelId,
        @JsonProperty("message_id") UUID messageId,
        @JsonProperty("status") BroadcastRecipientStatus status,
        @JsonProperty("error") String error) {

    static BroadcastRecipientResponse of(final ChatBroadcastRecipient recipient) {
        return new BroadcastRecipientResponse(recipient.getUserId(), recipient.getCourseId(),
                recipient.getChannelId(), recipient.getMessageId(), recipient.getStatus(),
                recipient.getError());
    }
}
