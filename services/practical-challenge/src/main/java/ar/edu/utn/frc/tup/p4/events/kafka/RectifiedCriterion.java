package ar.edu.utn.frc.tup.p4.events.kafka;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentCriterion;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentKind;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;

/**
 * One criterion or dimension entry inside {@link GradeRectifiedPayload} for {@code CHALLENGE_GRADE_RECTIFIED}.
 *
 * @param kind entry discriminator ({@code CRITERION} or {@code DIMENSION})
 * @param criterionId stable criterion identifier or dimension name
 * @param label human-readable label, or null
 * @param weight configured percentage weight (0 to 100)
 * @param effectiveWeight redistributed percentage weight applied to the grade (0 to 100)
 * @param score percentage score (0 to 100)
 * @param contribution weighted contribution reported by Practical (>= 0)
 * @param minimum required minimum score for a {@code CRITERION}, or null (omitted when null)
 * @param minimumMet whether a {@code CRITERION} met its minimum, or null (omitted when null)
 * @param notApplicable whether the entry is excluded from the grade
 * @param source evaluation source ({@code DETERMINISTIC} or {@code NON_DETERMINISTIC}), or null
 * @param capped for {@code DIMENSION} entries, whether the correctness threshold cap zeroed its contribution
 *        (omitted when null)
 */
@SuppressWarnings("PMD.CommentSize")
public record RectifiedCriterion(
        @JsonProperty("kind") GradeAdjustmentKind kind,
        @JsonProperty("criterion_id") String criterionId,
        @JsonProperty("label") String label,
        @JsonProperty("weight") BigDecimal weight,
        @JsonProperty("effective_weight") BigDecimal effectiveWeight,
        @JsonProperty("score") BigDecimal score,
        @JsonProperty("contribution") BigDecimal contribution,
        @JsonProperty("minimum") @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal minimum,
        @JsonProperty("minimum_met") @JsonInclude(JsonInclude.Include.NON_NULL) Boolean minimumMet,
        @JsonProperty("not_applicable") boolean notApplicable,
        @JsonProperty("source") String source,
        @JsonProperty("capped") @JsonInclude(JsonInclude.Include.NON_NULL) Boolean capped) {

    /**
     * Maps a persisted {@link GradeAdjustmentCriterion} snapshot to its wire representation,
     * omitting the local {@code edited} flag.
     *
     * @param criterion the persisted criterion or dimension snapshot
     * @return the wire payload entry
     */
    public static RectifiedCriterion from(GradeAdjustmentCriterion criterion) {
        return new RectifiedCriterion(
                criterion.kind(),
                criterion.criterionId(),
                criterion.label(),
                criterion.weight(),
                criterion.effectiveWeight(),
                criterion.score(),
                criterion.contribution(),
                criterion.minimum(),
                criterion.minimumMet(),
                criterion.notApplicable(),
                mapWireSource(criterion.kind(), criterion.source()),
                criterion.capped());
    }

    private static String mapWireSource(GradeAdjustmentKind kind, String source) {
        if (kind == GradeAdjustmentKind.DIMENSION
                && ("SANDBOX".equals(source) || "STATIC".equals(source))) {
            return "DETERMINISTIC";
        }
        return source;
    }
}
