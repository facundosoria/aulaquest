package ar.edu.utn.frc.tup.p4.shared.api.progress;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Frequency distribution of final scores across percentage ranges.
 *
 * @param range0To19 scores in [0, 20)
 * @param range20To39 scores in [20, 40)
 * @param range40To59 scores in [40, 60)
 * @param range60To79 scores in [60, 80)
 * @param range80To100 scores in [80, 100]
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Frequency distribution of final scores across percentage ranges")
public record CourseGradeScoreDistributionResponse(
        @Schema(description = "Count of scores in range 0-19")
        @JsonProperty("0-19")
        int range0To19,

        @Schema(description = "Count of scores in range 20-39")
        @JsonProperty("20-39")
        int range20To39,

        @Schema(description = "Count of scores in range 40-59")
        @JsonProperty("40-59")
        int range40To59,

        @Schema(description = "Count of scores in range 60-79")
        @JsonProperty("60-79")
        int range60To79,

        @Schema(description = "Count of scores in range 80-100")
        @JsonProperty("80-100")
        int range80To100) {
}
