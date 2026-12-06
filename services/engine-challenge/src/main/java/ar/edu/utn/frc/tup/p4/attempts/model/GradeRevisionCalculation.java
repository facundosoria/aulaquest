package ar.edu.utn.frc.tup.p4.attempts.model;

import ar.edu.utn.frc.tup.p4.attempts.integration.RectifiedCriterion;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionCriterionEntity;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Pure calculation of quality, required minimums, and XP shares from a practical revision's
 * persisted criterion or dimension rows.
 */
@SuppressWarnings("PMD.CommentSize")
public final class GradeRevisionCalculation {

    /** Decimal scale of the resulting quality. */
    private static final int QUALITY_SCALE = 2;

    private GradeRevisionCalculation() {
    }

    /**
     * Authoritative values derived from a revision breakdown.
     *
     * @param quality overall percentage from 0 to 100, rounded HALF_UP to two decimals once
     * @param requiredMinimumsMet recalculated minimums flag when at least one applicable criterion defines
     *        a minimum, or {@code null} when none does or the breakdown uses dimensions
     * @param shares per-row contributions used to split proportional experience
     * @param dimensions {@code true} when all rows are {@link RectifiedCriterion.Kind#DIMENSION}
     */
    public record Calculation(
            BigDecimal quality,
            Boolean requiredMinimumsMet,
            List<ExperienceBreakdown.CriterionShare> shares,
            boolean dimensions) {
    }

    /**
     * Calculates quality, minimums compliance, and XP shares from the revision's stored rows.
     *
     * @param rows persisted criterion or dimension rows of the revision (non-empty)
     * @return calculated quality, effective minimums flag, shares, and dimension marker
     */
    public static Calculation calculate(List<AttemptGradeRevisionCriterionEntity> rows) {
        Objects.requireNonNull(rows, "rows");
        if (rows.isEmpty()) {
            throw new IllegalArgumentException("rows must not be empty");
        }
        boolean allDimensions = isDimensionBreakdown(rows);
        BigDecimal sum = BigDecimal.ZERO;
        List<ExperienceBreakdown.CriterionShare> shares = new ArrayList<>(rows.size());
        boolean hasApplicableMinimum = false;
        boolean allMinimumsMet = true;
        for (AttemptGradeRevisionCriterionEntity row : rows) {
            BigDecimal contribution = effectiveContribution(row);
            sum = sum.add(contribution);
            shares.add(new ExperienceBreakdown.CriterionShare(row.getCriterionId(), contribution));
            if (isCriterionRow(row)) {
                Boolean met = effectiveMinimumMet(row);
                if (met != null) {
                    hasApplicableMinimum = true;
                    if (Boolean.FALSE.equals(met)) {
                        allMinimumsMet = false;
                    }
                }
            }
        }
        BigDecimal quality = sum.setScale(QUALITY_SCALE, RoundingMode.HALF_UP);
        Boolean minimumsMet = hasApplicableMinimum && !allDimensions
                ? Boolean.valueOf(allMinimumsMet)
                : null;
        return new Calculation(quality, minimumsMet, List.copyOf(shares), allDimensions);
    }

    /**
     * Computes the Motor-authoritative contribution of a single revision row without intermediate rounding.
     *
     * @param row persisted revision row
     * @return the sent contribution for dimensions, {@code 0} when a criterion is not applicable,
     *         or {@code score * appliedWeight / 100} for applicable criteria
     */
    public static BigDecimal effectiveContribution(AttemptGradeRevisionCriterionEntity row) {
        if (isDimensionRow(row)) {
            return row.getContribution() == null ? BigDecimal.ZERO : row.getContribution();
        }
        if (row.isNotApplicable()) {
            return BigDecimal.ZERO;
        }
        BigDecimal appliedWeight = row.getEffectiveWeight() != null ? row.getEffectiveWeight() : row.getWeight();
        return row.getScore().multiply(appliedWeight).movePointLeft(QUALITY_SCALE);
    }

    /**
     * Evaluates whether an applicable criterion row meets its configured minimum score.
     *
     * @param row persisted revision row
     * @return {@code null} when not applicable, a dimension, or without a minimum; otherwise {@code score >= minimum}
     */
    public static Boolean effectiveMinimumMet(AttemptGradeRevisionCriterionEntity row) {
        if (row.isNotApplicable() || isDimensionRow(row) || row.getMinimum() == null) {
            return null;
        }
        return Boolean.valueOf(row.getScore().compareTo(row.getMinimum()) >= 0);
    }

    /**
     * Tells whether every row in the breakdown is a correction dimension.
     *
     * @param rows persisted revision rows
     * @return {@code true} when non-empty and all rows have kind {@code DIMENSION}
     */
    public static boolean isDimensionBreakdown(List<AttemptGradeRevisionCriterionEntity> rows) {
        return rows != null && !rows.isEmpty() && rows.stream().allMatch(GradeRevisionCalculation::isDimensionRow);
    }

    private static boolean isDimensionRow(AttemptGradeRevisionCriterionEntity row) {
        return RectifiedCriterion.Kind.DIMENSION.name().equals(row.getKind());
    }

    private static boolean isCriterionRow(AttemptGradeRevisionCriterionEntity row) {
        return !isDimensionRow(row);
    }
}
