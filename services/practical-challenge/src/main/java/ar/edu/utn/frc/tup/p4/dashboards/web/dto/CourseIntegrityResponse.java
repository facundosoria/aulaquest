package ar.edu.utn.frc.tup.p4.dashboards.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * One row per attempt of a challenge in a course, to decide which ones to open first. The counts are of signals to
 * review, never a verdict and never a score: no row says an attempt is fraudulent.
 *
 * @param courseId the course cohort
 * @param challengeId the challenge
 * @param generatedAt when the rows were computed
 * @param nextCursor where the next page starts, or null on the last page
 * @param attempts the rows of this page, in attempt id order
 */
@SuppressWarnings("PMD.CommentSize")
public record CourseIntegrityResponse(
        @JsonProperty("course_id") String courseId,
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("generated_at") Instant generatedAt,
        @JsonProperty("next_cursor") String nextCursor,
        @JsonProperty("attempts") List<Row> attempts) {

    /**
     * One attempt.
     *
     * @param attemptId the attempt
     * @param studentId the student
     * @param submitted whether the attempt was delivered
     * @param reviewSignalCount flags of behavior worth a look
     * @param integritySignalCount flags saying the evidence may be incomplete or altered
     * @param priorityCount flags that count toward the review priority: the review signals plus a chain break
     * @param maxSimilarity highest similarity with another submission of the course, or null when none
     * @param similarityLevel attention the highest similarity asks for: NONE, LOW, MEDIUM or HIGH
     * @param similarityStatus state of the comparison job, or NOT_REGISTERED
     * @param origin where the attempt ran: ENVIRONMENT, LEGACY or UNKNOWN
     * @param attemptOrdinal ordinal of the attempt among the attempts of its student, or null
     * @param submittedAt when the attempt was delivered, or null
     * @param correctionStatus status of its latest correction (COMPLETED, NO_COMPILE, ERROR, PARTIAL_PENDING), or
     *     null when it has none
     * @param quality quality of its latest correction, or null
     * @param mostSimilarAttemptId the attempt it resembles most, or null when none
     * @param mostSimilarStudentId the student of that attempt, or null
     */
    public record Row(
            @JsonProperty("attempt_id") String attemptId,
            @JsonProperty("student_id") String studentId,
            @JsonProperty("submitted") boolean submitted,
            @JsonProperty("review_signal_count") int reviewSignalCount,
            @JsonProperty("integrity_signal_count") int integritySignalCount,
            @JsonProperty("priority_count") int priorityCount,
            @JsonProperty("max_similarity") Double maxSimilarity,
            @JsonProperty("similarity_level") String similarityLevel,
            @JsonProperty("similarity_status") String similarityStatus,
            @JsonProperty("origin") String origin,
            @JsonProperty("attempt_ordinal") Integer attemptOrdinal,
            @JsonProperty("submitted_at") Instant submittedAt,
            @JsonProperty("correction_status") String correctionStatus,
            @JsonProperty("quality") BigDecimal quality,
            @JsonProperty("most_similar_attempt_id") String mostSimilarAttemptId,
            @JsonProperty("most_similar_student_id") String mostSimilarStudentId) {
    }
}
