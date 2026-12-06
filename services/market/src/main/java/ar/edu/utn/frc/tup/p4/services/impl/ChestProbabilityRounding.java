package ar.edu.utn.frc.tup.p4.services.impl;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Rounds the probabilities of a chest as a set, so they add up to exactly
 * 100.00 (US-12003 T02 / Task #12013).
 *
 * <p>Largest remainder in hundredths, with exact fractions: each prize takes
 * the floor of its exact value, and the missing hundredths go, one each, to
 * the largest remainders; equal remainders follow list order. A drawable
 * prize left at 0.00 rises to 0.01, taken one hundredth at a time from the
 * prize with the largest rounded value at that moment; among equal values,
 * from the one with the smallest exact value, and then from the last in the
 * list. So a more probable prize is never shown below a less probable
 * one.</p>
 */
final class ChestProbabilityRounding {

    /** Hundredths in 100.00 %. */
    static final long WHOLE = 10_000L;

    /** Decimals of a probability. */
    private static final int SCALE = 2;

    private ChestProbabilityRounding() {
        // Utility class.
    }

    /**
     * Rounds the exact probabilities {@code numerators[i] / denominators[i]}
     * (in hundredths) of a chest.
     *
     * @param numerators weight of the prize rarity times {@link #WHOLE}; 0
     *                   when the rarity has weight 0
     * @param denominators sum of the weights of the rarities with prizes
     *                     times the prizes of the rarity; always above 0
     * @return percentages with scale 2, aligned with the input
     */
    static List<BigDecimal> round(long[] numerators, long... denominators) {
        long[] cents = new long[numerators.length];
        long[] remainders = new long[numerators.length];
        long missing = WHOLE;
        for (int index = 0; index < numerators.length; index++) {
            cents[index] = numerators[index] / denominators[index];
            remainders[index] = numerators[index] % denominators[index];
            missing -= cents[index];
        }
        distributeLeftover(cents, remainders, denominators, missing);
        applyFloor(cents, numerators, denominators);
        List<BigDecimal> probabilities = new ArrayList<>(cents.length);
        for (long value : cents) {
            probabilities.add(BigDecimal.valueOf(value, SCALE));
        }
        return probabilities;
    }

    /**
     * Gives one hundredth to each of the {@code missing} prizes with the
     * largest remainder; equal remainders follow list order.
     *
     * @param cents floors, updated in place
     * @param remainders remainder of each prize over its denominator
     * @param denominators denominator of each prize
     * @param missing hundredths left to reach {@link #WHOLE}
     */
    private static void distributeLeftover(long[] cents, long[] remainders, long[] denominators, long missing) {
        List<Integer> candidates = new ArrayList<>();
        for (int index = 0; index < remainders.length; index++) {
            if (remainders[index] > 0) {
                candidates.add(index);
            }
        }
        Comparator<Integer> largestFirst = (left, right) -> Long.compare(
                remainders[right] * denominators[left], remainders[left] * denominators[right]);
        candidates.sort(largestFirst.thenComparing(Comparator.naturalOrder()));
        for (int rank = 0; rank < missing; rank++) {
            cents[candidates.get(rank)]++;
        }
    }

    /**
     * Raises each drawable prize left at 0 to one hundredth, taken from the
     * prize that {@link #donor} picks at that moment.
     *
     * @param cents rounded hundredths, updated in place
     * @param numerators numerator of each prize; 0 means it cannot be drawn
     * @param denominators denominator of each prize
     */
    private static void applyFloor(long[] cents, long[] numerators, long... denominators) {
        for (int index = 0; index < cents.length; index++) {
            if (numerators[index] > 0 && cents[index] == 0) {
                cents[donor(cents, numerators, denominators)]--;
                cents[index] = 1;
            }
        }
    }

    /**
     * Picks the prize that gives one hundredth: the largest rounded value;
     * among equal values, the smallest exact value, and then the last in the
     * list.
     *
     * @param cents rounded hundredths
     * @param numerators numerator of each prize
     * @param denominators denominator of each prize
     * @return index of the donor
     */
    private static int donor(long[] cents, long[] numerators, long... denominators) {
        int donor = 0;
        for (int index = 1; index < cents.length; index++) {
            boolean larger = cents[index] > cents[donor];
            boolean tiedAndNotMoreExact = cents[index] == cents[donor]
                    && numerators[index] * denominators[donor] <= numerators[donor] * denominators[index];
            if (larger || tiedAndNotMoreExact) {
                donor = index;
            }
        }
        return donor;
    }
}
