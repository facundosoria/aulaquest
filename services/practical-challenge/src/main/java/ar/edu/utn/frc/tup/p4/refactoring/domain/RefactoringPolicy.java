package ar.edu.utn.frc.tup.p4.refactoring.domain;

import java.math.BigDecimal;

/**
 * Deterministic policy of a refactoring challenge, read from the hidden
 * {@code tests/refactoring.yml} manifest. Both gates are mandatory: the
 * manifest must declare them as {@code true}. It never carries baseline
 * values: the baseline is computed by the platform from the starter.
 *
 * @param minComplexityImprovementPct minimum complexity improvement, as a
 *        percentage of the baseline score
 * @param maxStyleRegressionPct maximum accepted style regression, as a
 *        percentage of the baseline score
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.UnusedAssignment"})
public record RefactoringPolicy(BigDecimal minComplexityImprovementPct, BigDecimal maxStyleRegressionPct) {

    /** Policy version this implementation understands. */
    public static final int SCHEMA_VERSION = 1;

    /**
     * Copies the thresholds so the policy stays immutable.
     */
    public RefactoringPolicy {
        minComplexityImprovementPct = minComplexityImprovementPct == null
                ? BigDecimal.ZERO : minComplexityImprovementPct;
        maxStyleRegressionPct = maxStyleRegressionPct == null ? BigDecimal.ZERO : maxStyleRegressionPct;
    }
}
