package ar.edu.utn.frc.tup.p4.assessment.review.domain;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/**
 * One review round of a submitted attempt, written by one professor.
 *
 * <p>A review starts as a {@link State#DRAFT} that only its author sees. Publishing it seals it:
 * a {@link State#PUBLISHED} review is never changed, and the next round is a new review.
 *
 * @param reviewId the review
 * @param attemptId the reviewed attempt
 * @param submissionSha the frozen submission the comments point at
 * @param reviewerId the professor who wrote it
 * @param state where the review stands
 * @param summary the optional closing summary, set on publication
 * @param createdAt when the draft was started
 * @param updatedAt the last change
 * @param publishedAt when it was published, or null while it is a draft
 */
@SuppressWarnings("PMD.CommentSize")
public record CodeReview(UUID reviewId, String attemptId, String submissionSha, String reviewerId, State state,
        String summary, Instant createdAt, Instant updatedAt, Instant publishedAt) {

    /** Where a review stands. */
    public enum State {
        /** Open to its author only. */
        DRAFT,
        /** Sealed and visible to the attempt's reviewers. */
        PUBLISHED;

        /**
         * Parses a stored state name.
         * @param value the stored name
         * @return the state
         */
        public static State parse(String value) {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        }
    }
}
