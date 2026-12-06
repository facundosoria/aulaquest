package ar.edu.utn.frc.tup.p4.community.posts.dtos;

import ar.edu.utn.frc.tup.p4.community.posts.validation.ValidVoteValue;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;

/**
 * Request payload for voting on a post or answer.
 *
 * @param value vote direction: 1 for upvote, -1 for downvote
 */
public record VoteRequest(
        @NotNull(message = "value must not be null")
        @ValidVoteValue(message = "value must be either 1 or -1")
        @JsonProperty("value")
        Integer value
) {
}
