package com.utn.socialnotifications.chat.poll;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * Body of creating a poll.
 *
 * @param question question shown above the options.
 * @param options options in display order.
 * @param selectionMode SINGLE or MULTIPLE.
 * @param clientMessageId optional idempotency key for the underlying message.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.UnusedAssignment"})
public record CreatePollRequest(
        @JsonProperty("question") String question,
        @JsonProperty("options") List<String> options,
        @JsonProperty("selection_mode") ChatSelectionMode selectionMode,
        @JsonProperty("client_message_id") String clientMessageId) {

    /**
     * Keeps the option list immutable and never null.
     *
     * @param question question.
     * @param options options.
     * @param selectionMode selection mode.
     * @param clientMessageId idempotency key.
     */
    public CreatePollRequest {
        options = options == null ? List.of() : List.copyOf(options);
    }
}
