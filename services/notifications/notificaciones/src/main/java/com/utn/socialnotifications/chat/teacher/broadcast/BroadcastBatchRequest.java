package com.utn.socialnotifications.chat.teacher.broadcast;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.UUID;

/**
 * Request payload for teacher broadcast batch message sending (L5; Santoro requirement).
 *
 * @param recipientUserIds list of target student UUIDs (at least 1, max 500).
 * @param messageContent content of the message to send to each student (up to 2000 characters).
 * @param batchId optional client-provided batch correlation identifier for batch idempotency.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.UnusedAssignment"})
public record BroadcastBatchRequest(
        @JsonProperty("recipient_user_ids") List<UUID> recipientUserIds,
        @JsonProperty("message_content") String messageContent,
        @JsonProperty("batch_id") String batchId) {

    /**
     * Creates an immutable defensive copy of recipient IDs.
     *
     * @param recipientUserIds list of target student UUIDs.
     * @param messageContent content of the message.
     * @param batchId optional correlation ID.
     */
    public BroadcastBatchRequest {
        recipientUserIds = recipientUserIds == null ? List.of() : List.copyOf(recipientUserIds);
    }
}
