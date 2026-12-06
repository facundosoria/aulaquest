package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.CriterionSource;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

/**
 * One rubric criterion or correction dimension of the current applied grade revision.
 *
 * <p>Preserves the flat shape of {@link AttemptCriterionResponse} and adds {@code kind} and
 * {@code capped} so callers can distinguish criterion-based and dimension-based rectifications.
 *
 * @param criterionId criterion or dimension identifier, unique within the revision
 * @param label readable criterion or dimension name, or null when absent
 * @param description public text that explains the criterion, or null when absent
 * @param source how the entry was evaluated, or null when unknown
 * @param weight configured weight in percent; configured weights sum to 100
 * @param effectiveWeight weight applied after redistributing non-applicable entries
 * @param notApplicable whether the entry was excluded from the grade
 * @param minimum minimum score the criterion had to reach, or null when none applies
 * @param minimumMet Motor-derived compliance ({@code score >= minimum}) for criteria, or null when not applicable
 * @param score percentage score from 0 to 100
 * @param contribution Motor-authoritative contribution for criteria, or preserved contribution for dimensions
 * @param feedback published explanation of the criterion result, or null when absent
 * @param scoringGuidance guidance explaining how the criterion is scored, or null when absent
 * @param feedbackLanguage language of the criterion feedback ({@code es}, {@code en}, {@code pt}), or null
 * @param kind breakdown entry kind ({@code CRITERION} or {@code DIMENSION})
 * @param capped whether a dimension was zeroed by the correctness cap; null for criteria
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "One rubric criterion or correction dimension of the current applied grade revision")
public record AttemptRectifiedCriterionResponse(
        @Schema(description = "Criterion or dimension identifier, unique within the revision")
        @JsonProperty("criterion_id")
        String criterionId,

        @Schema(description = "Readable criterion or dimension name; null when absent")
        String label,

        @Schema(description = "Public text that explains the criterion; null when absent")
        String description,

        @Schema(description = "How the entry was evaluated; null when unknown")
        CriterionSource source,

        @Schema(description = "Configured weight in percent; configured weights sum to 100")
        BigDecimal weight,

        @Schema(description = "Weight applied after redistributing non-applicable entries")
        @JsonProperty("effective_weight")
        BigDecimal effectiveWeight,

        @Schema(description = "Whether the entry was excluded from the grade")
        @JsonProperty("not_applicable")
        boolean notApplicable,

        @Schema(description = "Minimum score the criterion had to reach; null when none applies")
        BigDecimal minimum,

        @Schema(description = "Whether the criterion reached its minimum; null when none applies or for dimensions")
        @JsonProperty("minimum_met")
        Boolean minimumMet,

        @Schema(description = "Score obtained in the criterion or dimension, from 0 to 100")
        BigDecimal score,

        @Schema(description = "Weighted contribution of the criterion or dimension")
        BigDecimal contribution,

        @Schema(description = "Published explanation of the criterion result; null when absent")
        String feedback,

        @Schema(description = "Guidance explaining how the criterion is scored; null when absent")
        @JsonProperty("scoring_guidance")
        String scoringGuidance,

        @Schema(description = "Language of the criterion feedback (es, en, pt); null when absent")
        @JsonProperty("feedback_language")
        String feedbackLanguage,

        @Schema(description = "Breakdown entry kind: CRITERION or DIMENSION",
                allowableValues = {"CRITERION", "DIMENSION"})
        String kind,

        @Schema(description = "Whether a dimension was zeroed by the correctness threshold cap; null for criteria")
        Boolean capped
) {
}
