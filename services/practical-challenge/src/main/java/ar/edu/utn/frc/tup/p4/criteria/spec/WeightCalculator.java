package ar.edu.utn.frc.tup.p4.criteria.spec;

import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.engine.aggregation.Apportionment;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Computes the weights the engine really uses: dimensions that do not apply to the language are
 * left out and the rest are renormalized, and the criteria of the block share it by importance
 * level or by exact weight. Rounding is apportioned so every group adds up to exactly 100.00.
 */
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
final class WeightCalculator {

    /** Key of the criteria block among the dimensions. */
    static final String BLOCK_KEY = "custom_criteria";

    /** Percentage base. */
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** Decimal places shown. */
    private static final int SCALE = 2;

    /** Precision of the exact ratios. */
    private static final MathContext EXACT = new MathContext(30, RoundingMode.HALF_UP);

    /**
     * A criterion as the calculator sees it.
     *
     * @param id id of the criterion
     * @param enabled whether the rubric enabled it
     * @param applicability support of the language
     * @param level importance level, or 0 when it has an exact weight
     * @param exact exact percentage of the block, or null when it has a level
     */
    record Entry(String id, boolean enabled, Applicability applicability, int level, BigDecimal exact) {

        boolean active() {
            return enabled && applicability != Applicability.NOT_APPLICABLE;
        }
    }

    /**
     * Share of the final grade of each dimension.
     * @param raw the configured weight of every dimension, by key, in display order
     * @param applicable the keys the language can produce
     * @param blockApplicable whether at least one criterion of the block applies
     * @return the shares, adding up to 100.00
     */
    Map<String, BigDecimal> dimensions(Map<String, Integer> raw, List<String> applicable, boolean blockApplicable) {
        List<String> keys = new ArrayList<>(raw.keySet());
        List<BigDecimal> weights = keys.stream().map(key -> usable(key, applicable, blockApplicable)
                ? BigDecimal.valueOf(raw.get(key)) : BigDecimal.ZERO).toList();
        BigDecimal sum = weights.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        List<BigDecimal> exact = weights.stream()
                .map(weight -> sum.signum() == 0 ? BigDecimal.ZERO : weight.multiply(HUNDRED).divide(sum, EXACT))
                .toList();
        List<BigDecimal> rounded = Apportionment.apportion(exact, HUNDRED);
        Map<String, BigDecimal> shares = new LinkedHashMap<>();
        for (int index = 0; index < keys.size(); index++) {
            shares.put(keys.get(index), rounded.get(index));
        }
        return shares;
    }

    /**
     * Share of every criterion inside the block.
     * @param entries the criteria, in rubric order
     * @return the percentage of the block of each one, in the same order; 0 for the ones that do not count
     */
    List<BigDecimal> inBlock(List<Entry> entries) {
        BigDecimal exactSum = entries.stream().filter(Entry::active).map(Entry::exact)
                .filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
        long levelSum = entries.stream().filter(Entry::active).filter(entry -> entry.exact() == null)
                .mapToLong(Entry::level).sum();
        BigDecimal remainder = levelSum == 0 ? BigDecimal.ZERO : HUNDRED.subtract(exactSum);
        BigDecimal scale = levelSum == 0 && exactSum.signum() > 0 ? HUNDRED.divide(exactSum, EXACT) : BigDecimal.ONE;
        List<BigDecimal> exact = entries.stream().map(entry -> {
            if (!entry.active()) {
                return BigDecimal.ZERO;
            }
            if (entry.exact() != null) {
                return entry.exact().multiply(scale, EXACT);
            }
            return remainder.multiply(BigDecimal.valueOf(entry.level())).divide(BigDecimal.valueOf(levelSum), EXACT);
        }).toList();
        boolean any = entries.stream().anyMatch(Entry::active);
        return any ? Apportionment.apportion(exact, HUNDRED) : exact.stream().map(zero -> BigDecimal.ZERO
                .setScale(SCALE, RoundingMode.HALF_UP)).toList();
    }

    /**
     * Share of the final grade of a criterion.
     * @param inBlock percentage of the block
     * @param blockShare share of the final grade of the whole block
     * @return the percentage of the final grade
     */
    BigDecimal ofTotal(BigDecimal inBlock, BigDecimal blockShare) {
        return inBlock.multiply(blockShare).divide(HUNDRED, SCALE, RoundingMode.HALF_UP);
    }

    private boolean usable(String key, List<String> applicable, boolean blockApplicable) {
        return BLOCK_KEY.equals(key) ? blockApplicable : applicable.contains(key);
    }
}
