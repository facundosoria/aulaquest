package ar.edu.utn.frc.tup.p4.community.posts.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Response payload containing updated vote counters and user's active vote.
 *
 * @param score net score (upvotes minus downvotes)
 * @param upvotesCount total number of upvotes
 * @param downvotesCount total number of downvotes
 * @param myVote current user's active vote: 1, -1, or 0
 */
@SuppressWarnings("PMD.CommentSize")
public record VoteResponse(
        @JsonProperty("score")
        int score,

        @JsonProperty("upvotes_count")
        int upvotesCount,

        @JsonProperty("downvotes_count")
        int downvotesCount,

        @JsonProperty("my_vote")
        int myVote
) {
}
