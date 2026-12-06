package ar.edu.utn.frc.tup.p4.engine.rubric.plan;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** Pure global calculation, without premature totals or LLM subtotals. */
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class GradingPlanCalculator {
    /** Grade precision; accepted scores retain their original precision. */
    private static final int GRADE_SCALE = 2;
    /** Presentation cent, distributed without altering exact contributions. */
    private static final BigDecimal CENT = new BigDecimal("0.01");
    /** Scale of exact values that are not a terminating division by 100. */
    private static final int EXACT_SCALE = 12;
    /** Scale of the single division that produces the grade. */
    private static final int EXACT_GRADE_SCALE = 30;

    /**
     * Computes a global grade; not-applicable weight goes proportionally to the rest.
     * A not-applicable minimum is not enforced; pending states are never renormalized.
     * @param plan original immutable mathematical policy
     * @param results exactly one accepted state for every item, in any order
     * @return no grade until every item is resolved, or when no item applies
     */
    public Optional<CalculatedGrade> calculate(GradingPlan plan, List<GradingPlanItemResult> results) {
        var indexed = GradingPlanItemResult.indexFor(plan, results);
        if (indexed.values().stream().anyMatch(result -> result.state() != GradingPlanItemResult.State.EVALUATED
                && result.state() != GradingPlanItemResult.State.NOT_APPLICABLE)) {
            return Optional.empty();
        }
        BigDecimal applicableWeight = plan.items().stream()
                .filter(item -> indexed.get(item.itemId()).state() == GradingPlanItemResult.State.EVALUATED)
                .map(GradingPlan.Item::weight).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (applicableWeight.signum() == 0) {
            return Optional.empty();
        }
        var weighted = plan.items().stream()
                .map(item -> weigh(item, indexed.get(item.itemId()), applicableWeight)).toList();
        BigDecimal grade = exactGrade(plan, indexed, applicableWeight);
        var failedMinima = weighted.stream().filter(item -> item.applicable() && item.item().minimum() != null
                && item.score().compareTo(item.item().minimum()) < 0).map(item -> item.item().itemId()).toList();
        return Optional.of(new CalculatedGrade(grade,
                grade.compareTo(plan.passingThreshold()) >= 0 && failedMinima.isEmpty(),
                failedMinima, reconcileDisplayedContributions(weighted, grade)));
    }

    /**
     * Computes the grade of a plan whose AI items are still waiting: a pending item leaves the calculation like a
     * not-applicable one, so its weight goes proportionally to the rest and its minimum is not enforced. Any other
     * unresolved state still yields no grade, and so does a plan where nothing but pending items could count.
     * @param plan original immutable mathematical policy
     * @param results exactly one state for every item, in any order
     * @return the provisional grade, or empty when no resolved item can carry it
     */
    public Optional<CalculatedGrade> calculateProvisional(GradingPlan plan, List<GradingPlanItemResult> results) {
        if (results == null) {
            throw new IllegalArgumentException("Results must cover exactly the original plan items");
        }
        var withoutPending = results.stream().map(result -> result != null
                && result.state() == GradingPlanItemResult.State.AI_PENDING
                ? new GradingPlanItemResult(result.itemId(), GradingPlanItemResult.State.NOT_APPLICABLE, null)
                : result).toList();
        return calculate(plan, withoutPending);
    }

    /**
     * The grade from the exact weighted sum, rounded once. Summing the per-item contributions, each already
     * rounded to 12 decimals, could land on the other side of a half-cent tie than the exact value, so no
     * weights announced to a consumer could reproduce the grade. Only the contributions are rounded for display.
     * The quotient is taken at 30 decimals: scores have at most 12 and weights 2, so a value that is not exactly
     * a tie is at least about 1e-21 away from it and the second rounding cannot change the outcome.
     * @param plan original policy
     * @param indexed results by item identity
     * @param applicableWeight total original weight of the evaluated items, above zero
     * @return the global grade with two decimals
     */
    private static BigDecimal exactGrade(GradingPlan plan, Map<String, GradingPlanItemResult> indexed,
            BigDecimal applicableWeight) {
        BigDecimal numerator = plan.items().stream()
                .filter(item -> indexed.get(item.itemId()).state() == GradingPlanItemResult.State.EVALUATED)
                .map(item -> indexed.get(item.itemId()).score().multiply(item.weight()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return numerator.divide(applicableWeight, EXACT_GRADE_SCALE, RoundingMode.HALF_UP)
                .setScale(GRADE_SCALE, RoundingMode.HALF_UP);
    }

    private static WeightedItem weigh(GradingPlan.Item item, GradingPlanItemResult result, BigDecimal applicableWeight) {
        if (result.state() != GradingPlanItemResult.State.EVALUATED) {
            BigDecimal none = BigDecimal.ZERO.setScale(GRADE_SCALE);
            return new WeightedItem(item, null, BigDecimal.ZERO, none, none, false);
        }
        BigDecimal score = result.score();
        boolean whole = applicableWeight.compareTo(GradingPlan.HUNDRED) == 0;
        BigDecimal effective = whole ? item.weight()
                : item.weight().multiply(GradingPlan.HUNDRED).divide(applicableWeight, EXACT_SCALE, RoundingMode.HALF_UP);
        BigDecimal exact = whole ? score.multiply(item.weight()).divide(GradingPlan.HUNDRED)
                : score.multiply(item.weight()).divide(applicableWeight, EXACT_SCALE, RoundingMode.HALF_UP);
        return new WeightedItem(item, score, effective, exact, exact.setScale(GRADE_SCALE, RoundingMode.DOWN), true);
    }

    private static List<WeightedItem> reconcileDisplayedContributions(List<WeightedItem> weighted, BigDecimal grade) {
        BigDecimal truncated = weighted.stream().map(WeightedItem::contribution).reduce(BigDecimal.ZERO, BigDecimal::add);
        int residualCents = Math.max(0, grade.subtract(truncated).movePointRight(GRADE_SCALE).intValueExact());
        Set<String> roundedUp = weighted.stream().filter(WeightedItem::applicable).sorted(Comparator
                .comparing((WeightedItem item) -> item.exactContribution().subtract(item.contribution())).reversed()
                .thenComparing(item -> item.item().itemId()))
                .limit(residualCents).map(item -> item.item().itemId()).collect(Collectors.toSet());
        return weighted.stream().map(item -> new WeightedItem(item.item(), item.score(), item.effectiveWeight(), item.exactContribution(),
                roundedUp.contains(item.item().itemId()) ? item.contribution().add(CENT) : item.contribution(),
                item.applicable())).toList();
    }

    /**
     * @param item original policy of this independently weighted criterion
     * @param score accepted measurement; null when not applicable
     * @param effectiveWeight weight after redistribution; zero if not applicable
     * @param exactContribution unrounded audit value
     * @param contribution reconciled value
     * @param applicable false when declared not applicable
     * @param refId optional deterministic or LLM reference identity from the pinned plan document
     * @param label optional public criterion label
     * @param description optional public criterion description
     * @param feedback optional student-visible explanation
     * @param scoringGuidance optional full-score guidance
     */
    public record WeightedItem(GradingPlan.Item item, BigDecimal score, BigDecimal effectiveWeight,
                               BigDecimal exactContribution, BigDecimal contribution, boolean applicable,
                               String refId, String label, String description, String feedback,
                               String scoringGuidance) {
        /**
         * Creates a weighted item without publication metadata.
         * @param policy original policy
         * @param acceptedScore accepted measurement
         * @param redistributedWeight weight after redistribution
         * @param unroundedContribution unrounded audit value
         * @param reconciledContribution reconciled value
         * @param isApplicable false when declared not applicable
         */
        public WeightedItem(GradingPlan.Item policy, BigDecimal acceptedScore, BigDecimal redistributedWeight,
                            BigDecimal unroundedContribution, BigDecimal reconciledContribution,
                            boolean isApplicable) {
            this(policy, acceptedScore, redistributedWeight, unroundedContribution, reconciledContribution,
                    isApplicable, null, null, null, null, null);
        }

        /**
         * Returns a copy carrying the criterion metadata for publication and Motor handoff.
         * @param itemLabel public criterion label
         * @param itemDescription public criterion description
         * @param itemFeedback student-visible explanation
         * @param itemScoringGuidance full-score guidance
         * @return enriched copy
         */
        public WeightedItem withMetadata(String itemLabel, String itemDescription, String itemFeedback,
                                         String itemScoringGuidance) {
            return withMetadata(refId, itemLabel, itemDescription, itemFeedback, itemScoringGuidance);
        }

        /**
         * Returns a copy carrying the reference identity and criterion metadata for publication and Motor handoff.
         * @param itemRefId pinned reference identity from the plan document
         * @param itemLabel public criterion label
         * @param itemDescription public criterion description
         * @param itemFeedback student-visible explanation
         * @param itemScoringGuidance full-score guidance
         * @return enriched copy
         */
        public WeightedItem withMetadata(String itemRefId, String itemLabel, String itemDescription,
                                         String itemFeedback, String itemScoringGuidance) {
            return new WeightedItem(item, score, effectiveWeight, exactContribution, contribution, applicable,
                    itemRefId, itemLabel, itemDescription, itemFeedback, itemScoringGuidance);
        }
    }

    /**
     * Mathematical result only; not a correction or publication DTO.
     * @param automaticGrade global weighted grade, rounded once using HALF_UP
     * @param suggestedPass whether grade and all configured minima are met
     * @param failedMinimumItemIds identities of items below their minima
     * @param items immutable breakdown in original plan order
     */
    @SuppressWarnings("PMD.UnusedAssignment")
    public record CalculatedGrade(BigDecimal automaticGrade, boolean suggestedPass,
                                  List<String> failedMinimumItemIds, List<WeightedItem> items) {
        /** Captures the numeric explanation and failed-minimum audit. */
        public CalculatedGrade {
            failedMinimumItemIds = List.copyOf(failedMinimumItemIds);
            items = List.copyOf(items);
        }
    }
}
