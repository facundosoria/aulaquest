package ar.edu.utn.frc.tup.p4.criteria.spec;

import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.spec.WeightCalculator.Entry;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Locks the weight arithmetic the engine grades with: inapplicable dimensions are dropped and the rest
 * renormalized, and every group is apportioned so it sums to exactly 100.00.
 */
class WeightCalculatorTest {

    private final WeightCalculator calculator = new WeightCalculator();

    private static BigDecimal sum(Collection<BigDecimal> values) {
        return values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static Entry level(String id, int level) {
        return new Entry(id, true, Applicability.APPLICABLE, level, null);
    }

    private static Entry exact(String id, String percentage) {
        return new Entry(id, true, Applicability.APPLICABLE, 0, new BigDecimal(percentage));
    }

    @Test
    void dimensionsDropNonApplicableKeysAndRenormalize() {
        Map<String, Integer> raw = new LinkedHashMap<>();
        raw.put("tests", 40);
        raw.put("style", 40);
        raw.put("custom_criteria", 20);

        Map<String, BigDecimal> shares = calculator.dimensions(raw, List.of("tests", "style"), false);

        assertThat(shares.get("tests")).isEqualByComparingTo("50.00");
        assertThat(shares.get("style")).isEqualByComparingTo("50.00");
        assertThat(shares.get("custom_criteria")).isEqualByComparingTo("0.00");
    }

    @Test
    void dimensionsKeepTheBlockWhenAtLeastOneCriterionApplies() {
        Map<String, Integer> raw = new LinkedHashMap<>();
        raw.put("tests", 50);
        raw.put("custom_criteria", 50);

        Map<String, BigDecimal> shares = calculator.dimensions(raw, List.of("tests"), true);

        assertThat(shares.get("tests")).isEqualByComparingTo("50.00");
        assertThat(shares.get("custom_criteria")).isEqualByComparingTo("50.00");
    }

    @Test
    void dimensionsApportionThirdsToExactlyOneHundred() {
        Map<String, Integer> raw = new LinkedHashMap<>();
        raw.put("a", 1);
        raw.put("b", 1);
        raw.put("c", 1);

        Map<String, BigDecimal> shares = calculator.dimensions(raw, List.of("a", "b", "c"), false);

        assertThat(sum(shares.values())).isEqualByComparingTo("100.00");
        // The leftover cent goes to exactly one key; the other two keep the floor.
        assertThat(shares.values()).filteredOn(share -> share.compareTo(new BigDecimal("33.34")) == 0).hasSize(1);
        assertThat(shares.values()).filteredOn(share -> share.compareTo(new BigDecimal("33.33")) == 0).hasSize(2);
    }

    @Test
    void dimensionsAreAllZeroWhenNothingIsUsable() {
        Map<String, BigDecimal> shares = calculator.dimensions(Map.of("tests", 10), List.of(), false);

        assertThat(shares.get("tests")).isEqualByComparingTo("0.00");
    }

    @Test
    void dimensionsPreserveDisplayOrder() {
        Map<String, Integer> raw = new LinkedHashMap<>();
        raw.put("z", 1);
        raw.put("a", 1);

        assertThat(calculator.dimensions(raw, List.of("z", "a"), false).keySet()).containsExactly("z", "a");
    }

    @Test
    void inBlockSharesByImportanceLevel() {
        List<BigDecimal> shares = calculator.inBlock(List.of(level("a", 1), level("b", 3)));

        assertThat(shares.get(0)).isEqualByComparingTo("25.00");
        assertThat(shares.get(1)).isEqualByComparingTo("75.00");
    }

    @Test
    void inBlockGivesLevelCriteriaWhatExactWeightsLeave() {
        List<BigDecimal> shares = calculator.inBlock(List.of(exact("a", "40"), level("b", 1), level("c", 1)));

        assertThat(shares.get(0)).isEqualByComparingTo("40.00");
        assertThat(shares.get(1)).isEqualByComparingTo("30.00");
        assertThat(shares.get(2)).isEqualByComparingTo("30.00");
    }

    @Test
    void inBlockRescalesExactWeightsWhenNoLevelCriterionIsLeft() {
        List<BigDecimal> shares = calculator.inBlock(List.of(exact("a", "20"), exact("b", "20")));

        assertThat(shares.get(0)).isEqualByComparingTo("50.00");
        assertThat(shares.get(1)).isEqualByComparingTo("50.00");
    }

    @Test
    void inBlockIgnoresDisabledAndNotApplicableCriteria() {
        List<BigDecimal> shares = calculator.inBlock(List.of(
                level("on", 2),
                new Entry("off", false, Applicability.APPLICABLE, 2, null),
                new Entry("n/a", true, Applicability.NOT_APPLICABLE, 2, null),
                new Entry("partial", true, Applicability.PARTIAL, 2, null)));

        assertThat(shares.get(0)).isEqualByComparingTo("50.00");
        assertThat(shares.get(1)).isEqualByComparingTo("0");
        assertThat(shares.get(2)).isEqualByComparingTo("0");
        // PARTIAL still counts: only NOT_APPLICABLE is left out.
        assertThat(shares.get(3)).isEqualByComparingTo("50.00");
    }

    @Test
    void inBlockIsAllZeroWhenNoCriterionIsActive() {
        List<BigDecimal> shares = calculator.inBlock(List.of(
                new Entry("a", false, Applicability.APPLICABLE, 1, null),
                new Entry("b", true, Applicability.NOT_APPLICABLE, 1, null)));

        assertThat(shares).allSatisfy(share -> assertThat(share).isEqualByComparingTo("0.00"));
    }

    @Test
    void ofTotalScalesTheBlockShareByTheCriterionShare() {
        assertThat(calculator.ofTotal(new BigDecimal("25.00"), new BigDecimal("40.00")))
                .isEqualByComparingTo("10.00");
        assertThat(calculator.ofTotal(new BigDecimal("33.33"), new BigDecimal("50.00")))
                .isEqualByComparingTo("16.67");
    }

    @Test
    void entryIsActiveOnlyWhenEnabledAndApplicable() {
        assertThat(level("a", 1).active()).isTrue();
        assertThat(new Entry("a", false, Applicability.APPLICABLE, 1, null).active()).isFalse();
        assertThat(new Entry("a", true, Applicability.NOT_APPLICABLE, 1, null).active()).isFalse();
    }
}
