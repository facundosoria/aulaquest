package ar.edu.utn.frc.tup.p4.assessment.review.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.ReviewMode;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * Review package of one attempt, as the teacher delivery tab reads it.
 *
 * @param attemptId the attempt
 * @param studentId the student who delivered
 * @param studentName the student name, when Practical knows it
 * @param studentNumber the student legajo
 * @param attemptNumber the ordinal of the attempt in the series
 * @param challengeId the practical challenge
 * @param challengeTitle the challenge title, when Practical knows it
 * @param submittedSha the frozen submission commit, or null when the attempt closed without a delivery
 * @param submittedAt moment of the submission
 * @param reviewMode how this delivery is reviewed
 * @param archiveAvailable the frozen snapshot can be packed for the reviewer mode
 * @param correctionAvailable a correction is associated with the attempt
 * @param tests summary of the correction cases, or null when there is none
 */
@SuppressWarnings("PMD.CommentSize")
public record ReviewPackageResponse(
        @JsonProperty("attempt_id") String attemptId,
        @JsonProperty("student_id") String studentId,
        @JsonProperty("student_name") @JsonInclude(JsonInclude.Include.ALWAYS) String studentName,
        @JsonProperty("student_number") String studentNumber,
        @JsonProperty("attempt_number") Integer attemptNumber,
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("challenge_title") @JsonInclude(JsonInclude.Include.ALWAYS) String challengeTitle,
        @JsonProperty("submitted_sha") String submittedSha,
        @JsonProperty("submitted_at") Instant submittedAt,
        @JsonProperty("review_mode") ReviewMode reviewMode,
        @JsonProperty("archive_available") boolean archiveAvailable,
        @JsonProperty("correction_available") boolean correctionAvailable,
        @JsonProperty("tests") @JsonInclude(JsonInclude.Include.ALWAYS) Tests tests) {

    /**
     * Summary of the correction tests.
     * @param total number of visible cases
     * @param passed cases that passed
     * @param failed cases that failed
     * @param skipped cases that were skipped
     */
    public record Tests(
            @JsonProperty("total") Integer total,
            @JsonProperty("passed") Integer passed,
            @JsonProperty("failed") Integer failed,
            @JsonProperty("skipped") Integer skipped) {
    }
}
