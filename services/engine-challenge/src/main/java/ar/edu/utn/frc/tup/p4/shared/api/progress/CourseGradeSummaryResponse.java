package ar.edu.utn.frc.tup.p4.shared.api.progress;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeRule;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeSummaryStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Summary view of course cohort grades, student outcomes and challenge metrics.
 *
 * @param courseId course cohort identifier
 * @param generatedAt instant the summary was generated in UTC
 * @param status availability status of summary data
 * @param rule aggregation rule applied
 * @param approvalThreshold approval score threshold applied
 * @param students student breakdown by academic status
 * @param finalScore statistics and distribution of final scores (excluding NOT_STARTED students)
 * @param challenges challenge-level metrics ordered by title
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Summary view of course cohort grades, student outcomes and challenge metrics")
public record CourseGradeSummaryResponse(
        @Schema(description = "Course cohort identifier")
        @JsonProperty("course_id")
        UUID courseId,

        @Schema(description = "Instant the summary was generated in UTC")
        @JsonProperty("generated_at")
        Instant generatedAt,

        @Schema(description = "Availability status of summary data")
        CourseGradeSummaryStatus status,

        @Schema(description = "Aggregation rule applied")
        CourseGradeRule rule,

        @Schema(description = "Approval score threshold applied")
        @JsonProperty("approval_threshold")
        int approvalThreshold,

        @Schema(description = "Student breakdown by academic status")
        CourseGradeSummaryStudentsResponse students,

        @Schema(description = "Statistics and distribution of final scores (excluding NOT_STARTED students)")
        @JsonProperty("final_score")
        CourseGradeSummaryFinalScoreResponse finalScore,

        @Schema(description = "Challenge-level metrics ordered by title")
        List<CourseGradeSummaryChallengeResponse> challenges) {
}
