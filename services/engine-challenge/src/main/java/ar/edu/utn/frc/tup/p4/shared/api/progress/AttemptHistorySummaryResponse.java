package ar.edu.utn.frc.tup.p4.shared.api.progress;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeRule;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Course-wide summary of student grade, progress and accumulated rewards.
 *
 * <p>Computed over all the student's challenges in the course, independent of pagination or query filters.
 *
 * @param studentId student the summary belongs to
 * @param finalScore average of the counted scores as a percentage, or null when nothing counts
 * @param status outcome of the student in the course
 * @param rule aggregation rule that produced the final score
 * @param approvalThreshold score a student must reach to be approved
 * @param calculatedAt instant the summary was computed
 * @param challengesTotal challenges considered for the course
 * @param challengesPassed challenges the student completed
 * @param mandatoryTotal mandatory challenges known for the course
 * @param mandatoryPassed mandatory challenges the student completed
 * @param pendingCorrection attempts of the course awaiting correction or manual grading
 * @param xp total experience points awarded across all visible attempts in the course
 * @param coins total coins awarded across all visible attempts in the course, scaled to 2 decimal places
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Course-wide summary of student grade, progress and accumulated rewards")
public record AttemptHistorySummaryResponse(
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

        @Schema(description = "Instant the summary was computed")
        @JsonProperty("calculated_at")
        LocalDateTime calculatedAt,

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

        @Schema(description = "Total experience points awarded across all visible attempts in the course")
        int xp,

        @Schema(description = "Total coins awarded across all visible attempts in the course, scaled to 2 decimal places")
        BigDecimal coins) {
}
