package ar.edu.utn.frc.tup.p4.assessment.adjustment.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentCriterion;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentKind;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;

/**
 * One criterion or dimension snapshot row exposed in a grade adjustment response.
 *
 * @param kind whether the entry is a {@code CRITERION} or {@code DIMENSION}
 * @param criterionId stable identifier of the criterion or dimension name
 * @param label human-readable label, or null
 * @param weight configured percentage weight (0 to 100)
 * @param effectiveWeight redistributed percentage weight applied to the grade (0 to 100)
 * @param score percentage score (0 to 100)
 * @param contribution weighted contribution to the revision grade (>= 0)
 * @param minimum required minimum score for a {@code CRITERION}, or null (omitted when null)
 * @param minimumMet whether a {@code CRITERION} met its minimum, or null (omitted when null)
 * @param notApplicable whether the entry is excluded from the grade
 * @param edited true only when the professor changed this entry's score in this revision
 * @param source evaluation source ({@code DETERMINISTIC} or {@code NON_DETERMINISTIC}), or null
 * @param capped for {@code DIMENSION} entries, whether the correctness threshold cap zeroed its contribution
 *        (omitted when null)
 */
@SuppressWarnings("PMD.CommentSize")
public record GradeAdjustmentCriterionResponse(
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
        @JsonProperty("edited") boolean edited,
        @JsonProperty("source") String source,
        @JsonProperty("capped") @JsonInclude(JsonInclude.Include.NON_NULL) Boolean capped) {

    /**
     * Maps a domain criterion/dimension snapshot to its wire representation.
     *
     * @param criterion the domain snapshot row
     * @return the wire DTO
     */
    public static GradeAdjustmentCriterionResponse from(GradeAdjustmentCriterion criterion) {
        return new GradeAdjustmentCriterionResponse(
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
                criterion.edited(),
                criterion.source(),
                criterion.capped());
    }
}
