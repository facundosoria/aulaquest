package ar.edu.utn.frc.tup.p4.engine.aggregation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

/**
 * Rounds amounts to two decimals so that the rounded amounts add up to a chosen total, using the
 * largest-remainder method. It is what keeps a perfect solution at 100.00 however the weights divide.
 */
@SuppressWarnings("PMD.CommentSize")
public final class Apportionment {

    /** Decimal places of every amount. */
    private static final int SCALE = 2;

    private Apportionment() {
    }

    /**
     * Rounds every amount to two decimals so that they add up to exactly {@code total}: each is
     * floored to the cent and the cents left over go to the largest fractional remainders, the
     * earliest first on a tie.
     * @param exact the amounts before rounding, not negative
     * @param total the sum the rounded amounts must reach, at two decimals
     * @return the rounded amounts, in the same order
     */
    public static List<BigDecimal> apportion(List<BigDecimal> exact, BigDecimal total) {
        BigDecimal exactSum = exact.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        if (exactSum.signum() == 0) {
            return exact.stream().map(value -> BigDecimal.ZERO.setScale(SCALE, RoundingMode.HALF_UP)).toList();
        }
        List<BigDecimal> floors = exact.stream().map(value -> value.setScale(SCALE, RoundingMode.FLOOR)).toList();
        BigDecimal floorSum = floors.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        int missingCents = total.subtract(floorSum).movePointRight(SCALE).intValue();
        List<Integer> byRemainder = IntStream.range(0, exact.size()).boxed()
                .sorted(Comparator.comparing((Integer index) -> exact.get(index).subtract(floors.get(index)))
                        .reversed())
                .toList();
        List<BigDecimal> rounded = new ArrayList<>(floors);
        for (int position = 0; position < missingCents && position < byRemainder.size(); position++) {
            int index = byRemainder.get(position);
            rounded.set(index, rounded.get(index).add(BigDecimal.valueOf(1, SCALE)));
        }
        return rounded;
    }
}
