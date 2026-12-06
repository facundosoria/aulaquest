package com.utn.socialnotifications.chat.poll;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * One option with its current vote count.
 *
 * @param optionId option identifier.
 * @param text option text.
 * @param votes number of selections.
 */
public record ChatPollOptionResponse(
        @JsonProperty("option_id") UUID optionId,
        @JsonProperty("text") String text,
        @JsonProperty("votes") long votes) {
}
