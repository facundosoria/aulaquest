package ar.edu.utn.frc.tup.p4.community.posts.domain;

/**
 * Domain record holding updated voting counters.
 *
 * @param score net score (upvotes minus downvotes)
 * @param upvotesCount total number of upvotes
 * @param downvotesCount total number of downvotes
 */
public record VoteCounts(int score, int upvotesCount, int downvotesCount) {
}
