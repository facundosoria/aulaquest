package com.utn.socialnotifications.chat.teacher.broadcast;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * Summary report of a teacher broadcast batch (L5).
 *
 * @param batchId identifier of the processed batch.
 * @param totalRecipients total target recipients in this batch.
 * @param sentCount number of messages successfully sent.
 * @param failedCount number of messages that failed delivery.
 * @param recipients individual delivery results per recipient.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.UnusedAssignment"})
public record BroadcastBatchResponse(
        @JsonProperty("batch_id") String batchId,
        @JsonProperty("total_recipients") int totalRecipients,
        @JsonProperty("sent_count") int sentCount,
        @JsonProperty("failed_count") int failedCount,
        @JsonProperty("recipients") List<BroadcastRecipientResult> recipients) {

    /**
     * Creates an immutable defensive copy of recipient delivery results.
     *
     * @param batchId batch identifier.
     * @param totalRecipients total recipients.
     * @param sentCount sent count.
     * @param failedCount failed count.
     * @param recipients individual results.
     */
    public BroadcastBatchResponse {
        recipients = recipients == null ? List.of() : List.copyOf(recipients);
    }
}
