package ar.edu.utn.frc.tup.p4.shared.api.progress;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Breakdown of students in a course cohort by academic grade status.
 *
 * @param total total students considered in the summary
 * @param approved students with an approved course grade
 * @param failed students with a failed course grade
 * @param inProgress students actively in progress with open or pending attempts
 * @param notStarted students who have not started any challenge attempts in the course
 * @param pendingCorrectionAttempts total attempts in the cohort awaiting grading or manual correction
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Breakdown of students in a course cohort by academic grade status")
public record CourseGradeSummaryStudentsResponse(
        @Schema(description = "Total students considered in the summary")
        int total,

        @Schema(description = "Students with an approved course grade")
        int approved,

        @Schema(description = "Students with a failed course grade")
        int failed,

        @Schema(description = "Students actively in progress with open or pending attempts")
        @JsonProperty("in_progress")
        int inProgress,

        @Schema(description = "Students who have not started any challenge attempts in the course")
        @JsonProperty("not_started")
        int notStarted,

        @Schema(description = "Total attempts in the cohort awaiting grading or manual correction")
        @JsonProperty("pending_correction_attempts")
        int pendingCorrectionAttempts) {
}
