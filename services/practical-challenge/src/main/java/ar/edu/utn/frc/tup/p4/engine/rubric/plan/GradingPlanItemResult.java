package ar.edu.utn.frc.tup.p4.engine.rubric.plan;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Accepted state for pure policy evaluation, not a model-output DTO.
 * Adapters must verify frozen provenance and required safety first.
 * @param itemId original plan item identity
 * @param state processing state; failed minima never change it into skipped
 * @param score accepted score for evaluated items; null for all other states
 */
@SuppressWarnings("PMD.CommentSize")
public record GradingPlanItemResult(String itemId, State state, BigDecimal score) {
    /** Distinguishes actual zero from missing, failed or unreviewed work. */
    public GradingPlanItemResult {
        GradingPlan.requireIdentifier(itemId);
        if (state == null) {
            throw new IllegalArgumentException("An item result state is required");
        }
        if (state == State.EVALUATED) {
            if (score == null || score.signum() < 0 || score.compareTo(GradingPlan.HUNDRED) > 0) {
                throw new IllegalArgumentException("An evaluated item requires an accepted score between 0 and 100");
            }
        } else if (score != null) {
            throw new IllegalArgumentException("An unresolved item must not contain a score");
        }
    }

    static Map<String, GradingPlanItemResult> indexFor(GradingPlan plan, List<GradingPlanItemResult> results) {
        if (plan == null || results == null || results.size() != plan.items().size()) {
            throw new IllegalArgumentException("Results must cover exactly the original plan items");
        }
        Map<String, GradingPlanItemResult> indexed = new HashMap<>();
        for (var result : results) {
            if (result == null || indexed.putIfAbsent(result.itemId(), result) != null) {
                throw new IllegalArgumentException("Item results must be non-null and unique");
            }
        }
        for (var item : plan.items()) {
            var result = indexed.get(item.itemId());
            if (result == null) {
                throw new IllegalArgumentException("Results must cover exactly the original plan items");
            }
            if (item.source() == GradingPlan.Source.NON_DETERMINISTIC && result.score() != null
                    && result.score().stripTrailingZeros().scale() > 0) {
                throw new IllegalArgumentException("Accepted LLM criterion scores must be integers");
            }
        }
        return Map.copyOf(indexed);
    }

    /** Processing states only; minimum failures are recorded separately. */
    public enum State {
        /** Not yet enabled by the ordering policy. */
        WAITING_TIER,
        /** Eligible for the coordinator to consider for dispatch. */
        READY,
        /** Work has started but no result is accepted yet. */
        RUNNING,
        /** An external provider or safety decision is outstanding. */
        WAITING_EXTERNAL,
        /** A retryable technical failure, never a score of zero. */
        RETRY_WAIT,
        /** Measurement and all required acceptance controls are resolved. */
        EVALUATED,
        /** Review is required, including unexpected non-applicability. */
        REVIEW_REQUIRED,
        /** Automatic work has been cancelled or superseded. */
        CANCELLED,
        /** Leaves the calculation; its weight is redistributed. */
        NOT_APPLICABLE,
        /** An AI item that keeps being retried in the background while a provisional grade stands without it. */
        AI_PENDING
    }
}
