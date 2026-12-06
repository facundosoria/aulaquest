package com.utn.socialnotifications.chat.broadcast;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One row of the diffusion history.
 *
 * @param broadcastId campaign identifier.
 * @param name campaign name.
 * @param createdAt creation instant.
 * @param recipientCount audience size.
 * @param courseNames distinct course names reached.
 * @param messageCount messages sent inside the campaign.
 * @param lastMessage newest message, used as the history preview.
 */
@SuppressWarnings("PMD.CommentSize")
public record BroadcastSummary(
        @JsonProperty("broadcast_id") UUID broadcastId,
        @JsonProperty("name") String name,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("recipient_count") int recipientCount,
        @JsonProperty("course_names") List<String> courseNames,
        @JsonProperty("message_count") long messageCount,
        @JsonProperty("last_message") BroadcastMessageSummary lastMessage) {
}
