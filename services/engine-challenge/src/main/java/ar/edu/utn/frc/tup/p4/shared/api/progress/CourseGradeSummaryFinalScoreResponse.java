package ar.edu.utn.frc.tup.p4.shared.api.progress;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

/**
 * Statistical summary and frequency distribution of final cohort scores.
 * Computed over students with an active final score (excluding NOT_STARTED students with null score).
 *
 * @param average arithmetic mean of active final scores, or null if no students have computed scores
 * @param median median value of active final scores, or null if no students have computed scores
 * @param distribution score frequency distribution across percentage intervals for active scores
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Statistical summary and frequency distribution of final cohort scores")
public record CourseGradeSummaryFinalScoreResponse(
        @Schema(description = "Arithmetic mean of active final scores, or null if no students have computed scores")
        BigDecimal average,

        @Schema(description = "Median value of active final scores, or null if no students have computed scores")
        BigDecimal median,

        @Schema(description = "Score frequency distribution across percentage intervals for active scores")
        CourseGradeScoreDistributionResponse distribution) {
}
