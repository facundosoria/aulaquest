package ar.edu.utn.frc.tup.p4.shared.api.progress;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeRule;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Course grade matrix: every student of the cohort against every challenge, in one read.
 *
 * @param courseId course cohort the matrix belongs to
 * @param calculatedAt instant the matrix was computed
 * @param rule aggregation rule that produced the final scores
 * @param approvalThreshold score a student must reach to be approved
 * @param challenges columns of the matrix, in the order every row follows
 * @param rows one row per student
 * @param totalElements students of the whole scope; more than the rows means another roster page
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Course grade matrix of every student against every challenge")
public record CourseGradeMatrixResponse(
        @Schema(description = "Course cohort the matrix belongs to")
        @JsonProperty("course_id")
        UUID courseId,

        @Schema(description = "Instant the matrix was computed")
        @JsonProperty("calculated_at")
        LocalDateTime calculatedAt,

        @Schema(description = "Aggregation rule that produced the final scores")
        CourseGradeRule rule,

        @Schema(description = "Score a student must reach to be approved")
        @JsonProperty("approval_threshold")
        int approvalThreshold,

        @Schema(description = "Columns of the matrix, in the order every row follows")
        List<CourseGradeMatrixChallengeResponse> challenges,

        @Schema(description = "One row per student")
        List<CourseGradeMatrixRowResponse> rows,

        @Schema(description = "Students of the whole scope; above the rows size, read the next roster page")
        @JsonProperty("total_elements")
        long totalElements) {
}
