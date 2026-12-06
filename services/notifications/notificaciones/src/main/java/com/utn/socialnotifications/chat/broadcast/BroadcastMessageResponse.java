package com.utn.socialnotifications.chat.broadcast;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One text sent inside a diffusion campaign, with the result of each recipient.
 *
 * @param broadcastId campaign identifier.
 * @param messageId message identifier.
 * @param body text sent.
 * @param sentAt send instant.
 * @param recipientCount recipients considered.
 * @param sentCount recipients delivered.
 * @param failedCount recipients that failed.
 * @param recipients per-recipient results.
 */
@SuppressWarnings("PMD.CommentSize")
public record BroadcastMessageResponse(
        @JsonProperty("broadcast_id") UUID broadcastId,
        @JsonProperty("message_id") UUID messageId,
        @JsonProperty("body") String body,
        @JsonProperty("sent_at") Instant sentAt,
        @JsonProperty("recipient_count") int recipientCount,
        @JsonProperty("sent_count") int sentCount,
        @JsonProperty("failed_count") int failedCount,
        @JsonProperty("recipients") List<BroadcastRecipientResponse> recipients) {
}
