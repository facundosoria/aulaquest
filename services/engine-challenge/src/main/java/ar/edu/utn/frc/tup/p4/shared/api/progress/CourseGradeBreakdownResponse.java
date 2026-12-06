package ar.edu.utn.frc.tup.p4.shared.api.progress;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeRule;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Grade breakdown of one student in one course: the final grade plus every challenge that composes it.
 *
 * @param studentId student the breakdown belongs to
 * @param finalScore average of the counted scores selected by the rule, or null when nothing counts
 * @param status outcome of the student in the course
 * @param rule aggregation rule that produced the final score
 * @param approvalThreshold score a student must reach to be approved
 * @param calculatedAt instant the breakdown was computed
 * @param challenges challenges considered for the course, in the order they are reported
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Grade breakdown of a student in a course cohort")
public record CourseGradeBreakdownResponse(
        @Schema(description = "Student the breakdown belongs to")
        @JsonProperty("student_id")
        UUID studentId,

        @Schema(description = "Average of the counted scores as a 0 to 100 percentage of each challenge's max_score, "
                + "or null when nothing counts. Per-challenge scores keep their version's max_score scale")
        @JsonProperty("final_score")
        BigDecimal finalScore,

        @Schema(description = "Outcome of the student in the course")
        CourseGradeStatus status,

        @Schema(description = "Aggregation rule that produced the final score")
        CourseGradeRule rule,

        @Schema(description = "Score a student must reach to be approved")
        @JsonProperty("approval_threshold")
        int approvalThreshold,

        @Schema(description = "Instant the breakdown was computed")
        @JsonProperty("calculated_at")
        LocalDateTime calculatedAt,

        @Schema(description = "Challenges considered for the course")
        List<CourseGradeChallengeResponse> challenges) {
}
