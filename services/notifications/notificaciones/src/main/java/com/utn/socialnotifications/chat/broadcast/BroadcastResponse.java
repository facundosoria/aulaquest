package com.utn.socialnotifications.chat.broadcast;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Campaign created with its first message.
 *
 * @param broadcastId campaign identifier.
 * @param name campaign name.
 * @param createdAt creation instant.
 * @param recipientCount audience size.
 * @param courseNames distinct course names reached.
 * @param message first message and its per-recipient results.
 */
@SuppressWarnings("PMD.CommentSize")
public record BroadcastResponse(
        @JsonProperty("broadcast_id") UUID broadcastId,
        @JsonProperty("name") String name,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("recipient_count") int recipientCount,
        @JsonProperty("course_names") List<String> courseNames,
        @JsonProperty("message") BroadcastMessageResponse message) {
}
