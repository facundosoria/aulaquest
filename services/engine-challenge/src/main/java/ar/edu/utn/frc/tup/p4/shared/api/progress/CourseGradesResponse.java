package ar.edu.utn.frc.tup.p4.shared.api.progress;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeRule;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Final grades of a whole course cohort.
 *
 * <p>The caller either names the students it is rendering or receives one roster page of the
 * students that hold an attempt in the course. {@code total_elements} counts the whole scope, so a
 * caller whose commission exceeds one page reads the next ones until it has every student.
 *
 * @param courseId course cohort the grades belong to
 * @param calculatedAt instant the grades were computed
 * @param rule aggregation rule that produced the final scores
 * @param approvalThreshold score a student must reach to be approved
 * @param content one entry per student, ordered by student identity
 * @param totalElements students of the whole scope, across every roster page
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Final grades of a course cohort")
public record CourseGradesResponse(
        @Schema(description = "Course cohort the grades belong to")
        @JsonProperty("course_id")
        UUID courseId,

        @Schema(description = "Instant the grades were computed")
        @JsonProperty("calculated_at")
        LocalDateTime calculatedAt,

        @Schema(description = "Aggregation rule that produced the final scores")
        CourseGradeRule rule,

        @Schema(description = "Score a student must reach to be approved")
        @JsonProperty("approval_threshold")
        int approvalThreshold,

        @Schema(description = "One entry per student, ordered by student identity")
        List<CourseGradeResponse> content,

        @Schema(description = "Students of the whole scope, across every roster page")
        @JsonProperty("total_elements")
        long totalElements) {
}
