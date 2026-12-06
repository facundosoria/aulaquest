package ar.edu.utn.frc.tup.p4.refactoring.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Deterministic percentage comparison between a frozen baseline and a
 * submitted or draft metric snapshot. The denominator never drops below one.
 */
public final class RefactoringComparison {

    /** Denominator floor. */
    private static final BigDecimal FLOOR = BigDecimal.ONE;

    /** Percentage scale. */
    private static final int SCALE = 2;

    /** Base of a percentage. */
    private static final BigDecimal BASE = BigDecimal.valueOf(100);

    private RefactoringComparison() {
    }

    /**
     * Complexity improvement, positive when the submitted score is higher.
     * @param baseline the frozen score
     * @param submitted the submitted or draft score
     * @return the percentage
     */
    public static BigDecimal complexityImprovementPct(BigDecimal baseline, BigDecimal submitted) {
        return percentage(submitted.subtract(baseline), baseline);
    }

    /**
     * Style regression, positive when the submitted score is lower.
     * @param baseline the frozen score
     * @param submitted the submitted or draft score
     * @return the percentage
     */
    public static BigDecimal styleRegressionPct(BigDecimal baseline, BigDecimal submitted) {
        return percentage(baseline.subtract(submitted), baseline);
    }

    private static BigDecimal percentage(BigDecimal delta, BigDecimal denominator) {
        BigDecimal safe = denominator.abs().compareTo(FLOOR) < 0 ? FLOOR : denominator.abs();
        return delta.multiply(BASE).divide(safe, SCALE, RoundingMode.HALF_UP);
    }
}
