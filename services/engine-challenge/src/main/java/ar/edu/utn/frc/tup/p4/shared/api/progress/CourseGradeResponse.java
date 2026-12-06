package ar.edu.utn.frc.tup.p4.shared.api.progress;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeRule;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Final grade of one student in one course cohort.
 *
 * <p>It is the same object a cohort page lists and the single-student grade returns, so a screen
 * that shows one row and a screen that shows the whole commission agree field by field.
 *
 * @param studentId student the grade belongs to
 * @param finalScore average of the counted scores selected by the rule, or null when nothing counts
 * @param status outcome of the student in the course
 * @param rule aggregation rule that produced the final score
 * @param approvalThreshold score a student must reach to be approved
 * @param challengesTotal challenges considered for the course
 * @param challengesPassed challenges the student completed
 * @param mandatoryTotal mandatory challenges known for the course
 * @param mandatoryPassed mandatory challenges the student completed
 * @param pendingCorrection attempts of the course awaiting correction or manual grading
 * @param lastActivityAt latest attempt activity of the student in the course, or null without attempts
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Final grade of a student in a course cohort")
public record CourseGradeResponse(
        @Schema(description = "Student the grade belongs to")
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

        @Schema(description = "Challenges considered for the course")
        @JsonProperty("challenges_total")
        int challengesTotal,

        @Schema(description = "Challenges the student completed")
        @JsonProperty("challenges_passed")
        int challengesPassed,

        @Schema(description = "Mandatory challenges known for the course")
        @JsonProperty("mandatory_total")
        int mandatoryTotal,

        @Schema(description = "Mandatory challenges the student completed")
        @JsonProperty("mandatory_passed")
        int mandatoryPassed,

        @Schema(description = "Attempts of the course awaiting correction or manual grading")
        @JsonProperty("pending_correction")
        int pendingCorrection,

        @Schema(description = "Latest attempt activity of the student in the course, or null without attempts")
        @JsonProperty("last_activity_at")
        LocalDateTime lastActivityAt) {
}
