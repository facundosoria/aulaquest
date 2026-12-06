package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.CriterionSource;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

/**
 * One rubric criterion of the correction that set a practical attempt result (G09-HU29).
 *
 * <p>The breakdown describes the original rubric of Tema 05 on the 0 to 100 percentage scale:
 * it is not the final adjusted grade, it is not on the challenge {@code max_score} scale, and it
 * does not reflect a later manual correction.
 *
 * @param criterionId rubric criterion identifier, unique within the attempt
 * @param label readable criterion name, or null when the corrector sent none
 * @param description public text that explains the criterion, or null when the corrector sent none
 * @param source how the criterion was evaluated, or null when the corrector published none
 * @param weight configured criterion weight in percent; the configured weights of one correction sum to 100
 * @param effectiveWeight weight applied after redistributing the criteria that do not apply;
 *        equal to the configured weight when the corrector published no redistribution
 * @param notApplicable whether the criterion was excluded from the grade
 * @param minimum minimum the criterion had to reach, or null when it had none
 * @param minimumMet whether the criterion reached its minimum, or null when it had none
 * @param score score obtained in the criterion, from 0 to 100
 * @param contribution weighted contribution of the criterion, calculated without per-criterion rounding
 * @param feedback published explanation of the criterion result, or null when there is none
 * @param scoringGuidance guidance explaining how the criterion is scored, or null for legacy rows
 * @param feedbackLanguage language of the criterion feedback ({@code es}, {@code en}, {@code pt}), or null for legacy
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "One rubric criterion of the correction that set a practical attempt result (G09-HU29)")
public record AttemptCriterionResponse(
        @Schema(description = "Rubric criterion identifier, unique within the attempt")
        @JsonProperty("criterion_id")
        String criterionId,

        @Schema(description = "Readable criterion name; null when the corrector sent none")
        String label,

        @Schema(description = "Public text that explains the criterion; null when the corrector sent none")
        String description,

        @Schema(description = "How the criterion was evaluated; null when the corrector published none")
        CriterionSource source,

        @Schema(description = "Configured criterion weight in percent; the configured weights sum to 100")
        BigDecimal weight,

        @Schema(description = "Weight applied after redistributing the criteria that do not apply")
        @JsonProperty("effective_weight")
        BigDecimal effectiveWeight,

        @Schema(description = "Whether the criterion was excluded from the grade")
        @JsonProperty("not_applicable")
        boolean notApplicable,

        @Schema(description = "Minimum the criterion had to reach; null when it had none")
        BigDecimal minimum,

        @Schema(description = "Whether the criterion reached its minimum; null when it had none")
        @JsonProperty("minimum_met")
        Boolean minimumMet,

        @Schema(description = "Score obtained in the criterion, from 0 to 100")
        BigDecimal score,

        @Schema(description = "Exact weighted contribution of the criterion")
        BigDecimal contribution,

        @Schema(description = "Published explanation of the criterion result; null when there is none")
        String feedback,

        @Schema(description = "Guidance explaining how the criterion is scored; null for legacy rows")
        @JsonProperty("scoring_guidance")
        String scoringGuidance,

        @Schema(description = "Language of the criterion feedback (es, en, pt); null for legacy rows")
        @JsonProperty("feedback_language")
        String feedbackLanguage
) {
}
