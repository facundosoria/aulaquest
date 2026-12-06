package ar.edu.utn.frc.tup.p4.criteria.eval;

import ar.edu.utn.frc.tup.p4.criteria.model.CriterionStatus;
import ar.edu.utn.frc.tup.p4.criteria.model.PendingPolicy;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.List;

/**
 * Combines the results of the criteria into the score of the block.
 *
 * <p>The rules, which are the ones the rubric author sees:
 * <ul>
 * <li>a COMPLETED criterion counts with its weight;</li>
 * <li>a NOT_APPLICABLE criterion is left out and the rest are renormalized, as it is done for the
 *     dimensions that do not apply;</li>
 * <li>a PENDING or ADVISORY_PENDING criterion never counts as zero. With the policy HOLD the whole
 *     block stays pending, so the quality is not final; with EXCLUDE it is left out like a criterion
 *     that does not apply, and it is listed in the evidence.</li>
 * </ul>
 */
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class CriteriaScorer {

    /** Percentage base. */
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** Decimal places of every score. */
    private static final int SCALE = 2;

    /** Precision of the weighted mean before rounding. */
    private static final MathContext EXACT = new MathContext(30, RoundingMode.HALF_UP);

    /**
     * Scores the block.
     * @param policy what to do with a pending criterion
     * @param results the results of every enabled criterion, in rubric order
     * @return the report of the block
     */
    public CriteriaReport score(PendingPolicy policy, List<CriterionResult> results) {
        boolean pending = results.stream().anyMatch(this::isPending);
        List<CriterionResult> counted = results.stream().filter(result -> result.status() == CriterionStatus.COMPLETED)
                .toList();
        BigDecimal countedWeight = counted.stream().map(CriterionResult::weightInBlock)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(SCALE, RoundingMode.HALF_UP);
        if (pending && policy == PendingPolicy.HOLD) {
            return new CriteriaReport(CriteriaReport.State.PENDING_REVIEW, null, countedWeight, policy, results);
        }
        if (counted.isEmpty() || countedWeight.signum() == 0) {
            return new CriteriaReport(CriteriaReport.State.NOT_APPLICABLE, null, countedWeight, policy, results);
        }
        BigDecimal weighted = counted.stream()
                .map(result -> result.score().multiply(result.weightInBlock()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal score = weighted.divide(counted.stream().map(CriterionResult::weightInBlock)
                .reduce(BigDecimal.ZERO, BigDecimal::add), EXACT).setScale(SCALE, RoundingMode.HALF_UP);
        return new CriteriaReport(CriteriaReport.State.COMPLETED, score.min(HUNDRED).max(BigDecimal.ZERO),
                countedWeight, policy, results);
    }

    private boolean isPending(CriterionResult result) {
        return result.status() == CriterionStatus.PENDING || result.status() == CriterionStatus.ADVISORY_PENDING;
    }
}
