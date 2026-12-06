package ar.edu.utn.frc.tup.p4.criteria.eval;

import ar.edu.utn.frc.tup.p4.criteria.model.PendingPolicy;

import java.math.BigDecimal;
import java.util.List;

/**
 * The result of the whole criteria block on one solution.
 *
 * @param state COMPLETED when it was scored, PENDING_REVIEW when a criterion is pending and the rubric
 *        holds the quality, NOT_APPLICABLE when no criterion counts for this solution
 * @param score 0 to 100, present only when COMPLETED
 * @param countedWeight percentage of the block that was really scored; 100 unless a criterion was
 *        left out
 * @param policy what the block does with a pending criterion
 * @param results every enabled criterion, in rubric order
 */
@SuppressWarnings("PMD.CommentSize")
public record CriteriaReport(State state, BigDecimal score, BigDecimal countedWeight, PendingPolicy policy,
        List<CriterionResult> results) {

    /**
     * State of the block.
     */
    public enum State {

        /** The block was scored. */
        COMPLETED,

        /** A criterion is pending and the rubric holds the quality. */
        PENDING_REVIEW,

        /** No criterion counts for this solution. */
        NOT_APPLICABLE
    }
}
