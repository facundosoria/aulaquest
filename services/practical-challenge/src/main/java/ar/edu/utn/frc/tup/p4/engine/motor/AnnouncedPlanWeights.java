package ar.edu.utn.frc.tup.p4.engine.motor;

import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator.WeightedItem;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

/**
 * Weights announced to Motor for the applicable criteria of a global plan.
 *
 * <p>Motor recalculates {@code round_half_up_2(sum(score * weight / 100))}. The announced weights keep two
 * invariants without ever touching a score:
 * <ol>
 * <li>they total exactly 100, the sub-unit residue of the 12 decimal redistribution going to the heaviest
 * criterion;</li>
 * <li>Motor's recalculation equals the published grade. The 12 decimal weights can leave the exact sum on the
 * other side of a half-cent tie, so while the exact sum is outside {@code [grade - 0.005, grade + 0.005)} the
 * smallest multiple of {@code 1e-12} of weight is moved between the lowest and the highest scored criteria
 * (towards the highest when the sum is too low, towards the lowest when it is too high). A shift never makes a
 * weight negative, and the total stays 100.</li>
 * </ol>
 * A plan without not applicable items already satisfies both invariants and keeps its original weights.
 */
@SuppressWarnings("PMD.CommentSize")
public final class AnnouncedPlanWeights {

    /** Total of the weights announced to Motor. */
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    /** Finest weight step, the scale of the redistribution. */
    private static final BigDecimal UNIT = new BigDecimal("0.000000000001");
    /** Decimals of a weight. */
    private static final int WEIGHT_SCALE = 12;
    /** Half of the last grade decimal, the rounding tie of Motor's grade. */
    private static final BigDecimal HALF_CENT = new BigDecimal("0.005");

    private AnnouncedPlanWeights() {
    }

    /**
     * Minimal input needed to reconcile announced weights against Motor's formula.
     *
     * @param effectiveWeight redistributed percentage weight of the applicable item
     * @param score effective score of the applicable item
     */
    public record WeightedScore(BigDecimal effectiveWeight, BigDecimal score) {
    }

    /**
     * Computes the announced weights.
     * @param applicable the applicable criteria, in announcement order, with their redistributed weights
     * @param grade the published global grade Motor has to reproduce
     * @return one weight per criterion, same order, total exactly 100
     * @throws IllegalStateException if no weight shift can make Motor reproduce the grade (all the remaining
     *         weight sits on criteria with the same score); the message carries no content
     */
    static List<BigDecimal> of(List<WeightedItem> applicable, BigDecimal grade) {
        return resolveWeights(
                applicable.stream()
                        .map(item -> new WeightedScore(item.effectiveWeight(), item.score()))
                        .toList(),
                grade);
    }

    /**
     * Computes the exact announced weights for applicable criteria so they sum to 100 and reproduce
     * the published grade under Motor's {@code round_half_up_2(sum(score * weight / 100))} rule.
     *
     * @param applicable applicable criteria in announcement order
     * @param grade published global grade Motor has to reproduce
     * @return one weight per criterion in the same order, totaling exactly 100
     */
    public static List<BigDecimal> resolveWeights(List<WeightedScore> applicable, BigDecimal grade) {
        int size = applicable.size();
        BigDecimal[] weights = applicable.stream().map(WeightedScore::effectiveWeight).toArray(BigDecimal[]::new);
        BigDecimal residual = HUNDRED.subtract(java.util.Arrays.stream(weights).reduce(BigDecimal.ZERO, BigDecimal::add));
        if (residual.signum() != 0) {
            int heaviest = IntStream.range(0, size).boxed().max(Comparator.comparing((Integer i) -> weights[i])
                    .thenComparing(Comparator.reverseOrder())).orElseThrow();
            weights[heaviest] = weights[heaviest].add(residual);
        }
        List<Integer> byScore = IntStream.range(0, size).boxed()
                .sorted(Comparator.comparing((Integer i) -> applicable.get(i).score())).toList();
        BigDecimal low = grade.subtract(HALF_CENT);
        BigDecimal high = grade.add(HALF_CENT);
        BigDecimal value = recalculated(applicable, weights);
        while (value.compareTo(low) < 0 || value.compareTo(high) >= 0) {
            boolean raise = value.compareTo(low) < 0;
            int from = source(byScore, weights, raise);
            int to = raise ? byScore.getLast() : byScore.getFirst();
            if (from < 0 || applicable.get(to).score().compareTo(applicable.get(from).score()) == 0) {
                throw new IllegalStateException("The announced weights cannot reproduce the published grade");
            }
            BigDecimal spread = applicable.get(to).score().subtract(applicable.get(from).score()).abs();
            BigDecimal perUnit = spread.multiply(UNIT).divide(HUNDRED);
            long needed = raise ? low.subtract(value).divide(perUnit, 0, RoundingMode.CEILING).longValueExact()
                    : value.subtract(high).divide(perUnit, 0, RoundingMode.FLOOR).longValueExact() + 1;
            long moved = Math.min(needed, weights[from].movePointRight(WEIGHT_SCALE).longValueExact());
            BigDecimal shift = UNIT.multiply(BigDecimal.valueOf(moved));
            weights[from] = weights[from].subtract(shift);
            weights[to] = weights[to].add(shift);
            value = recalculated(applicable, weights);
        }
        return List.of(weights);
    }

    /**
     * Motor's own formula, with no intermediate rounding.
     * @param applicable the criteria
     * @param weights their announced weights
     * @return the exact {@code sum(score * weight / 100)}
     */
    @SuppressWarnings("PMD.UseVarargs")
    private static BigDecimal recalculated(List<WeightedScore> applicable, BigDecimal[] weights) {
        BigDecimal total = BigDecimal.ZERO;
        for (int i = 0; i < weights.length; i++) {
            total = total.add(applicable.get(i).score().multiply(weights[i]));
        }
        return total.movePointLeft(2);
    }

    /**
     * Picks the criterion that gives weight away.
     * @param byScore criterion indexes from the lowest to the highest score
     * @param weights current weights
     * @param raise true to raise the recalculated grade
     * @return the lowest scored criterion with weight (raising) or the highest scored one (lowering); -1 if none
     */
    private static int source(List<Integer> byScore, BigDecimal[] weights, boolean raise) {
        List<Integer> order = raise ? byScore : byScore.reversed();
        return order.stream().filter(i -> weights[i].signum() > 0).findFirst().orElse(-1);
    }
}
