package ar.edu.utn.frc.tup.p4.engine.rubric.plan;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Immutable scoring policy, independent of legacy rubric blocks.
 * It does not activate grading, persist versions or authorize inference.
 * @param passingThreshold global grade required for suggested approval
 * @param items deterministic and LLM criteria, together totaling exactly 100
 */
@SuppressWarnings("PMD.UnusedAssignment")
public record GradingPlan(BigDecimal passingThreshold, List<Item> items) {
    /** Denominator and inclusive upper bound of percentages. */
    static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    /** Precision of teacher-configured percentages. */
    private static final int PERCENTAGE_SCALE = 2;
    /** Stable logical keys, independent of labels and provider map ordering. */
    private static final Pattern IDENTIFIER = Pattern.compile("[a-z][a-z0-9]*(?:_[a-z0-9]+)*");

    /** Validates global weights and defensively captures the items. */
    public GradingPlan {
        requirePercentage(passingThreshold, false);
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("A grading plan must contain at least one item");
        }
        Set<String> ids = new HashSet<>();
        for (Item item : items) {
            if (item == null || !ids.add(item.itemId())) {
                throw new IllegalArgumentException("Plan items must be non-null and have unique identifiers");
            }
        }
        if (items.stream().map(Item::weight).reduce(BigDecimal.ZERO, BigDecimal::add).compareTo(HUNDRED) != 0) {
            throw new IllegalArgumentException("All plan item weights must total exactly 100");
        }
        items = List.copyOf(items);
    }

    /**
     * Orders all criteria without exclusions based on source or minimum.
     * Equal priorities form a tier; lexical order only stabilizes presentation.
     * @return all configured criteria, highest priority first
     */
    public List<Item> executionOrder() {
        return items.stream().sorted(Comparator.comparingInt(Item::priority).reversed().thenComparing(Item::itemId)).toList();
    }

    /**
     * Identifies the earliest unfinished tier, ignoring minimum failures.
     * This is not dispatch authorization: the coordinator must handle running
     * work, reviews, cancellation, claims and provider permissions first.
     * @param results exactly one correlated result per plan item
     * @return unfinished items of the highest tier, or empty when all are resolved
     */
    public List<Item> nextTier(List<GradingPlanItemResult> results) {
        var indexed = GradingPlanItemResult.indexFor(this, results);
        var unfinished = executionOrder().stream()
                .filter(item -> indexed.get(item.itemId()).state() != GradingPlanItemResult.State.EVALUATED
                        && indexed.get(item.itemId()).state() != GradingPlanItemResult.State.NOT_APPLICABLE
                        && indexed.get(item.itemId()).state() != GradingPlanItemResult.State.AI_PENDING).toList();
        return unfinished.isEmpty() ? List.of() : unfinished.stream()
                .filter(item -> item.priority() == unfinished.getFirst().priority()).toList();
    }

    static void requirePercentage(BigDecimal value, boolean positive) {
        if (value == null || value.signum() < 0 || positive && value.signum() == 0
                || value.compareTo(HUNDRED) > 0 || value.stripTrailingZeros().scale() > PERCENTAGE_SCALE) {
            throw new IllegalArgumentException("Plan percentages must be in range with at most two decimal places");
        }
    }

    static void requireIdentifier(String value) {
        if (value == null || !IDENTIFIER.matcher(value).matches()) {
            throw new IllegalArgumentException("Plan item identifiers must use lowercase snake_case");
        }
    }

    /** Exclusive score owner of one globally weighted criterion. */
    public enum Source {
        /** Existing deterministic engine or catalog evaluator. */
        DETERMINISTIC,
        /** LLM evaluator, whose accepted scores must remain integers. */
        NON_DETERMINISTIC
    }

    /**
     * Scoring policy; adapter configuration is stored separately.
     * @param itemId unique logical identity inside the plan
     * @param source exclusive score owner
     * @param weight positive global percentage, not an internal block weight
     * @param priority positive execution priority, higher first
     * @param minimum optional minimum accepted score, never an execution gate
     */
    public record Item(String itemId, Source source, BigDecimal weight, int priority, BigDecimal minimum) {
        /** Rejects incomplete policy without echoing private input. */
        public Item {
            requireIdentifier(itemId);
            requirePercentage(weight, true);
            if (source == null || priority <= 0) {
                throw new IllegalArgumentException("Plan items require a score owner and a positive priority");
            }
            if (minimum != null) {
                requirePercentage(minimum, false);
            }
        }
    }
}
