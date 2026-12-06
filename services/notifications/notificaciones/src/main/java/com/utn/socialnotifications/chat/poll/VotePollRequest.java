package com.utn.socialnotifications.chat.poll;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.UUID;

/**
 * Body of voting or changing a vote.
 *
 * @param optionIds selected options.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.UnusedAssignment"})
public record VotePollRequest(
        @JsonProperty("option_ids") List<UUID> optionIds) {

    /**
     * Keeps the list immutable and never null.
     *
     * @param optionIds selected options.
     */
    public VotePollRequest {
        optionIds = optionIds == null ? List.of() : List.copyOf(optionIds);
    }
}
