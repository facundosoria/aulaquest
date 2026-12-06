package ar.edu.utn.frc.tup.p4.community.posts.repositories;

import ar.edu.utn.frc.tup.p4.community.posts.domain.VoteCounts;
import java.util.UUID;

/**
 * Custom repository contract for direct post database operations.
 */
@SuppressWarnings("PMD.CommentSize")
public interface PostRepositoryCustom {

    /**
     * Atomically increments views_count and returns the updated value from PostgreSQL.
     *
     * @param postId unique identifier of the post
     * @return updated views count after increment
     */
    int incrementAndGetViewsCount(UUID postId);

    /**
     * Atomically increments answers_count and returns the updated value.
     *
     * @param postId unique identifier of the post
     * @return updated answers count after increment
     */
    int incrementAndGetAnswersCount(UUID postId);

    /**
     * Atomically decrements answers_count, never below zero, and returns it.
     *
     * @param postId unique identifier of the post
     * @return updated answers count after decrement
     */
    int decrementAndGetAnswersCount(UUID postId);

    /**
     * Atomically updates post vote counters and score with given deltas.
     *
     * @param postId unique identifier of the post
     * @param deltaScore delta to apply to score
     * @param deltaUpvotes delta to apply to upvotes_count
     * @param deltaDownvotes delta to apply to downvotes_count
     * @return updated vote counters from database
     */
    VoteCounts updateVoteCounters(UUID postId, int deltaScore, int deltaUpvotes, int deltaDownvotes);

    /**
     * Adds a delta, never going below zero, to the usage count of every tag of a post. Moderation
     * uses it when a post is hidden (-1) or restored (+1): a hidden post does not count (HU-C6.2-T15).
     *
     * @param postId unique identifier of the post
     * @param delta delta to apply to tags.usage_count
     */
    void adjustTagUsage(UUID postId, int delta);
}
