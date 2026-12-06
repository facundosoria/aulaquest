package ar.edu.utn.frc.tup.p4.engine.aggregation;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Largest-remainder rounding: the rounded amounts must add up to exactly the requested total. */
class ApportionmentTest {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private static List<BigDecimal> amounts(String... values) {
        return java.util.Arrays.stream(values).map(BigDecimal::new).toList();
    }

    private static BigDecimal sum(List<BigDecimal> values) {
        return values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Test
    void thirdsAddUpToOneHundredWithTheLeftoverCentOnTheFirst() {
        List<BigDecimal> result = Apportionment.apportion(
                amounts("33.333333333333333333", "33.333333333333333333", "33.333333333333333333"), HUNDRED);

        assertThat(result).containsExactly(new BigDecimal("33.34"), new BigDecimal("33.33"),
                new BigDecimal("33.33"));
        assertThat(sum(result)).isEqualByComparingTo("100.00");
    }

    @Test
    void centsGoToTheLargestFractionalRemainders() {
        // floors: 10.00 + 20.00 + 69.00 = 99.00, so 100 cents are missing; remainders .50 .60 .90
        List<BigDecimal> result = Apportionment.apportion(amounts("10.5", "20.6", "68.9"), HUNDRED);

        assertThat(sum(result)).isEqualByComparingTo("100.00");
        assertThat(result.get(2)).isGreaterThanOrEqualTo(new BigDecimal("68.90"));
    }

    @Test
    void amountsAlreadyOnTheCentAreKeptUntouched() {
        List<BigDecimal> result = Apportionment.apportion(amounts("25.00", "75.00"), HUNDRED);

        assertThat(result).containsExactly(new BigDecimal("25.00"), new BigDecimal("75.00"));
    }

    @Test
    void orderOfTheInputIsPreserved() {
        List<BigDecimal> result = Apportionment.apportion(amounts("10.00", "60.00", "30.00"), HUNDRED);

        assertThat(result).containsExactly(new BigDecimal("10.00"), new BigDecimal("60.00"),
                new BigDecimal("30.00"));
    }

    @Test
    void allZeroInputStaysZeroAtTwoDecimals() {
        List<BigDecimal> result = Apportionment.apportion(amounts("0", "0"), HUNDRED);

        assertThat(result).allSatisfy(value -> {
            assertThat(value).isEqualByComparingTo("0");
            assertThat(value.scale()).isEqualTo(2);
        });
    }

    @Test
    void emptyInputGivesEmptyOutput() {
        assertThat(Apportionment.apportion(List.of(), HUNDRED)).isEmpty();
    }

    @Test
    void singleAmountReceivesTheWholeTotal() {
        assertThat(Apportionment.apportion(amounts("99.999"), HUNDRED)).containsExactly(new BigDecimal("100.00"));
    }

    @Test
    void worksForTotalsOtherThanOneHundred() {
        List<BigDecimal> result = Apportionment.apportion(amounts("0.3333333", "0.3333333", "0.3333333"),
                BigDecimal.ONE.setScale(2));

        assertThat(sum(result)).isEqualByComparingTo("1.00");
    }

    @Test
    void manySmallWeightsStillSumExactly() {
        String[] seventeenths = new String[17];
        java.util.Arrays.fill(seventeenths, "5.882352941176470588");

        List<BigDecimal> result = Apportionment.apportion(amounts(seventeenths), HUNDRED);

        assertThat(sum(result)).isEqualByComparingTo("100.00");
        assertThat(result).allSatisfy(value -> assertThat(value)
                .isBetween(new BigDecimal("5.88"), new BigDecimal("5.89")));
    }
}
