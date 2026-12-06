package ar.edu.utn.frc.tup.p4.shared.api.progress;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * Summary metrics of a single challenge within the course cohort.
 *
 * @param challengeId unique identifier of the challenge
 * @param title title of the challenge version, or null if unversioned
 * @param mandatory whether the challenge is mandatory in the course, or null if unspecified
 * @param approvalRatePct percentage of students who completed the challenge among those who attempted it
 * @param averageAttempts average normal attempts consumed among students who attempted it
 * @param avgResolutionSeconds average resolution duration in seconds of counted attempts, or null if none submitted
 * @param lateSubmissions count of students whose counted attempt was delivered late
 * @param pendingCorrection count of students with an attempt pending correction or manual grading
 * @param annulledAttempts count of attempts cancelled/annulled by staff
 * @param passed count of students whose counted result passed (verdict PASSED or challenge completed)
 * @param failed count of students whose counted result failed (verdict FAILED or challenge failed)
 * @param submitted count of students with a delivery: passed, failed and pending correction
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Summary metrics of a single challenge within the course cohort")
public record CourseGradeSummaryChallengeResponse(
        @Schema(description = "Unique identifier of the challenge")
        @JsonProperty("challenge_id")
        UUID challengeId,

        @Schema(description = "Title of the challenge version, or null if unversioned")
        String title,

        @Schema(description = "Whether the challenge is mandatory in the course, or null if unspecified")
        Boolean mandatory,

        @Schema(description = "Percentage of students who completed the challenge among those who attempted it")
        @JsonProperty("approval_rate_pct")
        BigDecimal approvalRatePct,

        @Schema(description = "Average normal attempts consumed among students who attempted it")
        @JsonProperty("average_attempts")
        BigDecimal averageAttempts,

        @Schema(description = "Average resolution duration in seconds of counted attempts, or null if none submitted")
        @JsonProperty("avg_resolution_seconds")
        Long avgResolutionSeconds,

        @Schema(description = "Count of students whose counted attempt was delivered late")
        @JsonProperty("late_submissions")
        int lateSubmissions,

        @Schema(description = "Count of students with an attempt pending correction or manual grading")
        @JsonProperty("pending_correction")
        int pendingCorrection,

        @Schema(description = "Count of attempts cancelled/annulled by staff")
        @JsonProperty("annulled_attempts")
        int annulledAttempts,

        @Schema(description = "Count of students whose counted result passed")
        int passed,

        @Schema(description = "Count of students whose counted result failed")
        int failed,

        @Schema(description = "Count of students with a delivery: passed, failed and pending correction")
        int submitted) {
}
