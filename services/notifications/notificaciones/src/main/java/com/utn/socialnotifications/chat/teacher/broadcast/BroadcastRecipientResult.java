package com.utn.socialnotifications.chat.teacher.broadcast;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Result of delivering a broadcast message to a single recipient (L5).
 *
 * @param recipientId student identifier.
 * @param channelId 1:1 direct channel identifier (null if failed before channel resolution).
 * @param messageId created message identifier (null if delivery failed).
 * @param status delivery status (SENT or FAILED).
 * @param error explanation if delivery failed (null if sent).
 */
@SuppressWarnings("PMD.CommentSize")
public record BroadcastRecipientResult(
        @JsonProperty("recipient_id") UUID recipientId,
        @JsonProperty("channel_id") UUID channelId,
        @JsonProperty("message_id") UUID messageId,
        @JsonProperty("status") BroadcastDeliveryStatus status,
        @JsonProperty("error") String error) {
}
