package ar.edu.utn.frc.tup.p4.assessment.adjustment.application;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentCriterion;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Pure calculation for criterion-based grade adjustments.
 *
 * <p>Computes exact per-criterion contributions ({@code score * effectiveWeight / 100}),
 * per-criterion minimum compliance, overall {@code requiredMinimumsMet}, and the final
 * {@code quality} rounded {@code HALF_UP} to two decimal places once at the end.
 */
@SuppressWarnings("PMD.CommentSize")
public final class CriterionGradeMath {

    /** Number of decimal places for the final quality grade and percentage shift. */
    private static final int GRADE_SCALE = 2;

    private CriterionGradeMath() {
    }

    /**
     * Calculates exact contributions, minimum compliance, and final quality for a snapshot
     * of criteria whose scores and {@code edited} flags are already set.
     *
     * @param criteria complete list of criteria in the revision
     * @return calculated quality, minimum compliance, and updated immutable criteria list
     */
    public static Result calculate(List<GradeAdjustmentCriterion> criteria) {
        Objects.requireNonNull(criteria, "criteria is required");
        BigDecimal weightedSum = BigDecimal.ZERO;
        boolean hasApplicableMinimum = false;
        boolean allMinimumsMet = true;
        List<GradeAdjustmentCriterion> updated = new ArrayList<>(criteria.size());

        for (GradeAdjustmentCriterion row : criteria) {
            Objects.requireNonNull(row, "criterion row is required");
            if (row.notApplicable()) {
                updated.add(new GradeAdjustmentCriterion(
                        row.kind(),
                        row.criterionId(),
                        row.label(),
                        row.weight(),
                        row.effectiveWeight(),
                        row.score(),
                        BigDecimal.ZERO,
                        row.minimum(),
                        null,
                        true,
                        row.edited(),
                        row.source(),
                        row.capped()));
                continue;
            }
            Objects.requireNonNull(row.score(), "score is required for applicable criterion");
            Objects.requireNonNull(row.effectiveWeight(), "effectiveWeight is required for applicable criterion");
            BigDecimal product = row.score().multiply(row.effectiveWeight());
            weightedSum = weightedSum.add(product);
            BigDecimal contribution = product.movePointLeft(GRADE_SCALE);

            Boolean minimumMet = null;
            if (row.minimum() != null) {
                hasApplicableMinimum = true;
                boolean met = row.score().compareTo(row.minimum()) >= 0;
                minimumMet = met;
                if (!met) {
                    allMinimumsMet = false;
                }
            }

            updated.add(new GradeAdjustmentCriterion(
                    row.kind(),
                    row.criterionId(),
                    row.label(),
                    row.weight(),
                    row.effectiveWeight(),
                    row.score(),
                    contribution,
                    row.minimum(),
                    minimumMet,
                    false,
                    row.edited(),
                    row.source(),
                    row.capped()));
        }

        BigDecimal quality = weightedSum.movePointLeft(GRADE_SCALE).setScale(GRADE_SCALE, RoundingMode.HALF_UP);
        Boolean requiredMinimumsMet = hasApplicableMinimum ? allMinimumsMet : null;
        return new Result(quality, requiredMinimumsMet, List.copyOf(updated));
    }

    /**
     * Result of a criterion or dimension grade calculation.
     *
     * @param quality overall grade rounded {@code HALF_UP} to two decimal places
     * @param requiredMinimumsMet whether all applicable criteria with a minimum passed,
     *        or {@code null} when none has a minimum
     * @param criteria immutable list of calculated criterion or dimension snapshots
     */
    public record Result(
            BigDecimal quality,
            Boolean requiredMinimumsMet,
            List<GradeAdjustmentCriterion> criteria) {

        /** Enforces an immutable criteria list. */
        public Result {
            criteria = List.copyOf(criteria);
        }
    }
}
