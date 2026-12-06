package ar.edu.utn.frc.tup.p4.assessment.adjustment.domain;

import java.math.BigDecimal;

/**
 * Immutable snapshot of one criterion or dimension row stored alongside a criterion-based
 * {@link GradeAdjustment}.
 *
 * @param kind whether the entry represents a rubric {@code CRITERION} or an engine {@code DIMENSION}
 * @param criterionId stable identifier of the criterion or dimension name
 * @param label human-readable label, or null when unavailable
 * @param weight configured percentage weight (0 to 100)
 * @param effectiveWeight redistributed percentage weight applied to the grade (0 to 100)
 * @param score percentage score (0 to 100)
 * @param contribution weighted contribution to the revision grade (>= 0)
 * @param minimum required minimum score for a {@code CRITERION} (0 to 100), or null
 * @param minimumMet whether a {@code CRITERION} met its minimum, or null
 * @param notApplicable whether the entry is excluded from the grade
 * @param edited true only for entries explicitly modified by the professor in this revision
 * @param source evaluation source ({@code DETERMINISTIC} or {@code NON_DETERMINISTIC}), or null
 * @param capped for {@code DIMENSION} entries, whether the correctness threshold cap zeroed its contribution;
 *        always null for {@code CRITERION}
 */
@SuppressWarnings("PMD.CommentSize")
public record GradeAdjustmentCriterion(
        GradeAdjustmentKind kind,
        String criterionId,
        String label,
        BigDecimal weight,
        BigDecimal effectiveWeight,
        BigDecimal score,
        BigDecimal contribution,
        BigDecimal minimum,
        Boolean minimumMet,
        boolean notApplicable,
        boolean edited,
        String source,
        Boolean capped) {
}
