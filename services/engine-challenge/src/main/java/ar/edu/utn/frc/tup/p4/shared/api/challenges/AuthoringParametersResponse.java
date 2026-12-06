package ar.edu.utn.frc.tup.p4.shared.api.challenges;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Map;

/**
 * Global Courses parameters that bound or explain what a professor configures. Read-only: the
 * authoring form uses it to show the real limits and amounts. These are global defaults, not the
 * effective value of every cohort: a cohort can override them for its attempts.
 *
 * @param maxRetries PAR-13, highest retries a challenge may allow
 * @param xpByDifficulty PAR-01, base experience by difficulty (easy, medium, hard, and custom keys)
 * @param xpByComplexity PAR-02, experience of a personalized challenge by complexity
 * @param qualityVariationPercent PAR-04, quality and resolution-time variation, in percent
 * @param aiAdjustmentPercent PAR-05, bonus or penalty for the use of AI, in percent
 * @param versions revision of every parameter, keyed by its PAR code
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Global Courses parameters the engine applies to what a professor configures")
public record AuthoringParametersResponse(
        @Schema(description = "PAR-13: highest retries a challenge may allow", example = "5")
        @JsonProperty("max_retries")
        int maxRetries,
        @Schema(description = "PAR-01: base experience by difficulty (easy, medium, hard, and custom keys)")
        @JsonProperty("xp_by_difficulty")
        Map<String, Integer> xpByDifficulty,
        @Schema(description = "PAR-02: experience of a personalized challenge by complexity")
        @JsonProperty("xp_by_complexity")
        Map<String, Integer> xpByComplexity,
        @Schema(description = "PAR-04: quality and resolution-time variation, in percent")
        @JsonProperty("quality_variation_percent")
        int qualityVariationPercent,
        @Schema(description = "PAR-05: bonus or penalty for the use of AI, in percent")
        @JsonProperty("ai_adjustment_percent")
        int aiAdjustmentPercent,
        @Schema(description = "Revision of every parameter, keyed by its PAR code")
        Map<String, Integer> versions
) {
}
