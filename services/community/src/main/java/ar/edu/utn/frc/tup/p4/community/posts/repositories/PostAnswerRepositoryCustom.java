package ar.edu.utn.frc.tup.p4.community.posts.repositories;

import ar.edu.utn.frc.tup.p4.community.posts.domain.VoteCounts;
import java.util.UUID;

/**
 * Custom repository contract for direct answer database operations.
 */
@SuppressWarnings("PMD.CommentSize")
public interface PostAnswerRepositoryCustom {

    /**
     * Atomically updates answer vote counters and score with given deltas.
     *
     * @param answerId unique identifier of the answer
     * @param deltaScore delta to apply to score
     * @param deltaUpvotes delta to apply to upvotes_count
     * @param deltaDownvotes delta to apply to downvotes_count
     * @return updated vote counters from database
     */
    VoteCounts updateVoteCounters(UUID answerId, int deltaScore, int deltaUpvotes, int deltaDownvotes);
}
