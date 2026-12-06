package ar.edu.utn.frc.tup.p4.dashboards.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;

/**
 * The integrity summary of a course for the Submissions page of the front: per challenge, the submitted attempts
 * with a similarity alert. Aggregates only, never identities.
 *
 * @param courseId the course cohort
 * @param generatedAt when the figures were read
 * @param totals the figures of the whole course, across every page
 * @param nextCursor where the next page of challenges starts, or null on the last page
 * @param challenges the challenges of this page that have alerts, in challenge id order
 */
@SuppressWarnings("PMD.CommentSize")
public record CourseIntegritySummaryResponse(
        @JsonProperty("course_id") String courseId,
        @JsonProperty("generated_at") Instant generatedAt,
        @JsonProperty("totals") Counts totals,
        @JsonProperty("next_cursor") String nextCursor,
        @JsonProperty("challenges") List<ChallengeCounts> challenges) {

    /**
     * The figures of the course.
     *
     * @param attemptsWithSimilarityAlert submitted attempts whose highest similarity is MEDIUM or more
     */
    public record Counts(
            @JsonProperty("attempts_with_similarity_alert") long attemptsWithSimilarityAlert) {
    }

    /**
     * The figures of one challenge.
     *
     * @param challengeId the challenge, the same id the attempt summary groups by
     * @param attemptsWithSimilarityAlert submitted attempts whose highest similarity is MEDIUM or more
     */
    public record ChallengeCounts(
            @JsonProperty("challenge_id") String challengeId,
            @JsonProperty("attempts_with_similarity_alert") long attemptsWithSimilarityAlert) {
    }
}
