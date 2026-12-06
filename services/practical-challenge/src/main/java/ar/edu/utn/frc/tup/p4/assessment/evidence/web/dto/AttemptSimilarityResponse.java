package ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.similarity.domain.MatchedFragment;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;

/**
 * The submissions of the same course that look like an attempt. A comparison to read, never an alert.
 *
 * @param attemptId the attempt read
 * @param status state of the comparison job: PENDING, CLAIMED, DONE, SKIPPED, FAILED or NOT_REGISTERED
 * @param algorithmVersion algorithm that produced the pairs
 * @param pairs the similar submissions, highest score first
 */
@SuppressWarnings("PMD.CommentSize")
public record AttemptSimilarityResponse(
        @JsonProperty("attempt_id") String attemptId,
        @JsonProperty("status") String status,
        @JsonProperty("algorithm_version") String algorithmVersion,
        @JsonProperty("pairs") List<Pair> pairs) {

    /**
     * One similar submission.
     *
     * @param otherAttemptId the other attempt, always of the same course
     * @param otherStudentId the other student
     * @param score similarity from 0 to 1
     * @param level attention the score asks for: LOW, MEDIUM or HIGH
     * @param computedAt when the pair was computed
     * @param fragments the shared stretches, written from the side of the attempt read
     * @param otherAttemptOrdinal ordinal of the other attempt among the attempts of its student, or null
     * @param otherSubmittedAt when the other attempt was delivered, or null
     */
    public record Pair(
            @JsonProperty("other_attempt_id") String otherAttemptId,
            @JsonProperty("other_student_id") String otherStudentId,
            @JsonProperty("score") double score,
            @JsonProperty("level") String level,
            @JsonProperty("computed_at") Instant computedAt,
            @JsonProperty("fragments") List<MatchedFragment> fragments,
            @JsonProperty("other_attempt_ordinal") Integer otherAttemptOrdinal,
            @JsonProperty("other_submitted_at") Instant otherSubmittedAt) {

        /**
         * A pair without the facts of the other attempt.
         * @param otherAttempt the other attempt
         * @param otherStudent the other student
         * @param similarity similarity
         * @param attention attention the score asks for
         * @param computed when the pair was computed
         * @param shared the shared stretches
         */
        public Pair(String otherAttempt, String otherStudent, double similarity, String attention, Instant computed,
                List<MatchedFragment> shared) {
            this(otherAttempt, otherStudent, similarity, attention, computed, shared, null, null);
        }
    }
}
