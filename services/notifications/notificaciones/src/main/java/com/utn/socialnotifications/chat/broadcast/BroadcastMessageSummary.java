package com.utn.socialnotifications.chat.broadcast;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * One message row of a campaign history without the per-recipient detail.
 *
 * @param messageId message identifier.
 * @param body text sent.
 * @param sentAt send instant.
 * @param recipientCount recipients considered.
 * @param sentCount recipients delivered.
 * @param failedCount recipients that failed.
 */
@SuppressWarnings("PMD.CommentSize")
public record BroadcastMessageSummary(
        @JsonProperty("message_id") UUID messageId,
        @JsonProperty("body") String body,
        @JsonProperty("sent_at") Instant sentAt,
        @JsonProperty("recipient_count") int recipientCount,
        @JsonProperty("sent_count") int sentCount,
        @JsonProperty("failed_count") int failedCount) {
}
