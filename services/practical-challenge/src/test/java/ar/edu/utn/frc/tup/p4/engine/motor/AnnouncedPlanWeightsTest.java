package ar.edu.utn.frc.tup.p4.engine.motor;

import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator.CalculatedGrade;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator.WeightedItem;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The weights announced to Motor total 100 and make Motor's own recalculation equal the published grade, for
 * grades produced by the real calculator and never with hand-built objects.
 */
class AnnouncedPlanWeightsTest {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    @Test
    void theReviewersHalfCentCaseNowReproducesThePublishedGrade() {
        // Original 5 / 1 / 94, scores 99.99 and 0, the third not applicable: (99.99 * 5) / 6 = 83.325 -> 83.33.
        var grade = grade("83.33", weights("5", "1", "94"), scores("99.99", "0", null));
        assertThat(grade.automaticGrade()).isEqualByComparingTo("83.33");
        var applicable = applicable(grade);
        var naive = List.of(new BigDecimal("83.333333333333"), new BigDecimal("16.666666666667"));
        assertThat(motor(applicable, naive)).as("the plain redistribution lands on the wrong side of the tie")
                .isEqualByComparingTo("83.32");

        var announced = AnnouncedPlanWeights.of(applicable, grade.automaticGrade());

        assertThat(sum(announced)).isEqualByComparingTo("100");
        assertThat(motor(applicable, announced)).isEqualByComparingTo("83.33");
        assertThat(announced).isNotEqualTo(naive);
        assertThat(announced.get(0)).isEqualByComparingTo("83.333333333334");
        assertThat(announced.get(1)).isEqualByComparingTo("16.666666666666");
        assertThat(applicable.stream().map(WeightedItem::score).toList()).usingComparatorForType(BigDecimal::compareTo,
                BigDecimal.class).containsExactly(new BigDecimal("99.99"), BigDecimal.ZERO);
    }

    @Test
    void aSingleRemainingCriterionCarriesTheWholeWeight() {
        var grade = grade("70", weights("60", "40"), scores("87.456", null));
        var announced = AnnouncedPlanWeights.of(applicable(grade), grade.automaticGrade());

        assertThat(grade.automaticGrade()).isEqualByComparingTo("87.46");
        assertThat(announced).hasSize(1);
        assertThat(announced.get(0)).isEqualByComparingTo("100");
        assertThat(motor(applicable(grade), announced)).isEqualByComparingTo("87.46");
    }

    @Test
    void aPlanWithoutNotApplicableItemsKeepsItsOriginalWeights() {
        var grade = grade("70", weights("25", "75"), scores("80.5", "60.25"));
        var announced = AnnouncedPlanWeights.of(applicable(grade), grade.automaticGrade());

        assertThat(grade.automaticGrade()).isEqualByComparingTo("65.31");
        assertThat(announced).containsExactly(new BigDecimal("25"), new BigDecimal("75"));
        assertThat(motor(applicable(grade), announced)).isEqualByComparingTo("65.31");
    }

    @Test
    void aTieBetweenTwoEvenlyWeightedCriteriaRoundsUpExactlyLikeTheGrade() {
        var grade = grade("50", weights("25", "50", "25"), scores("99.99", null, "0"));
        var announced = AnnouncedPlanWeights.of(applicable(grade), grade.automaticGrade());

        assertThat(grade.automaticGrade()).isEqualByComparingTo("50.00");
        assertThat(announced).usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                .containsExactly(new BigDecimal("50"), new BigDecimal("50"));
        assertThat(motor(applicable(grade), announced)).isEqualByComparingTo("50.00");
    }

    @Test
    void threeEqualWeightsKeepTheRepeatingThirdAndTotalExactlyOneHundred() {
        var grade = grade("20", weights("20", "20", "20", "40"), scores("10", "20", "31", null));
        var announced = AnnouncedPlanWeights.of(applicable(grade), grade.automaticGrade());

        assertThat(grade.automaticGrade()).isEqualByComparingTo("20.33");
        assertThat(announced).containsExactly(new BigDecimal("33.333333333334"), new BigDecimal("33.333333333333"),
                new BigDecimal("33.333333333333"));
        assertThat(sum(announced)).isEqualByComparingTo("100");
        assertThat(motor(applicable(grade), announced)).isEqualByComparingTo("20.33");
    }

    @Test
    void aVerySmallWeightStillSatisfiesBothInvariants() {
        var grade = grade("0.01", weights("0.01", "99.98", "0.01"), scores("100", "0", null));
        var announced = AnnouncedPlanWeights.of(applicable(grade), grade.automaticGrade());

        assertThat(grade.automaticGrade()).isEqualByComparingTo("0.01");
        assertThat(sum(announced)).isEqualByComparingTo("100");
        assertThat(motor(applicable(grade), announced)).isEqualByComparingTo("0.01");
        assertThat(announced.get(0)).isEqualByComparingTo("0.010001000100");
    }

    @Test
    void equalScoresNeedNoShiftWhateverTheWeights() {
        var grade = grade("70", weights("5", "1", "94"), scores("70", "70", null));
        var announced = AnnouncedPlanWeights.of(applicable(grade), grade.automaticGrade());

        assertThat(grade.automaticGrade()).isEqualByComparingTo("70.00");
        assertThat(sum(announced)).isEqualByComparingTo("100");
        assertThat(motor(applicable(grade), announced)).isEqualByComparingTo("70.00");
    }

    @Test
    void equalScoresOnAHalfCentTieAreReproducedBecauseTheGradeIsTheExactWeightedSum() {
        // 0.025 / 3 used to round the contributions down (grade 0.02) while Motor computes 0.025 -> 0.03.
        var grade = grade("0.02", weights("20", "20", "20", "40"), scores("0.025", "0.025", "0.025", null));
        var announced = AnnouncedPlanWeights.of(applicable(grade), grade.automaticGrade());

        assertThat(grade.automaticGrade()).isEqualByComparingTo("0.03");
        assertThat(sum(announced)).isEqualByComparingTo("100");
        assertThat(motor(applicable(grade), announced)).isEqualByComparingTo("0.03");
    }

    @Test
    void theReviewersEqualScoreCaseNowGivesSeventyPointZeroTwoAndIsReproduced() {
        var grade = grade("70", weights("20", "20", "20", "40"), scores("70.015", "70.015", "70.015", null));
        var announced = AnnouncedPlanWeights.of(applicable(grade), grade.automaticGrade());

        assertThat(grade.automaticGrade()).isEqualByComparingTo("70.02");
        assertThat(motor(applicable(grade), announced)).isEqualByComparingTo("70.02");
    }

    @Test
    void aGradeNoWeightCanReproduceFailsLoudlyWithoutContent() {
        // Not reachable with a grade from the calculator; kept as the guard the publication turns into a review.
        var grade = grade("0", weights("20", "20", "20", "40"), scores("0.025", "0.025", "0.025", null));
        var applicable = applicable(grade);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> AnnouncedPlanWeights.of(applicable, new BigDecimal("0.02")))
                .isInstanceOf(IllegalStateException.class).hasMessageNotContaining("0.025");
    }

    @Test
    void twoThousandRandomPlansKeepBothInvariantsWithoutChangingAnyScore() {
        Random random = new Random(20261026L);
        int shifted = 0;
        int unreachable = 0;
        int equalTies = 0;
        for (int round = 0; round < 2000; round++) {
            boolean reviewerShape = round % 4 == 0;
            if (round % 4 == 1) {
                equalScoreTie(random, round);
                equalTies++;
                continue;
            }
            List<BigDecimal> weights = reviewerShape ? weights("5", "1", "94") : randomWeights(random);
            List<BigDecimal> scores = new ArrayList<>();
            int applicableCount = reviewerShape ? 2 : 1 + random.nextInt(weights.size());
            for (int i = 0; i < weights.size(); i++) {
                boolean applicable = reviewerShape ? i < 2 : i < applicableCount;
                scores.add(applicable ? randomScore(random, reviewerShape) : null);
            }
            java.util.Collections.shuffle(scores.subList(0, reviewerShape ? 2 : scores.size()), random);
            CalculatedGrade grade = grade("50", weights, scores);
            var applicable = applicable(grade);
            List<BigDecimal> announced;
            try {
                announced = AnnouncedPlanWeights.of(applicable, grade.automaticGrade());
            } catch (IllegalStateException unfixable) {
                assertThat(applicable.stream().map(WeightedItem::score).distinct().count())
                        .as("only equal scores cannot be fixed by weights (round %s)", round).isEqualTo(1);
                unreachable++;
                continue;
            }
            assertThat(sum(announced)).as("total, round %s", round).isEqualByComparingTo("100");
            assertThat(motor(applicable, announced)).as("motor grade, round %s", round)
                    .isEqualByComparingTo(grade.automaticGrade());
            assertThat(announced).allSatisfy(weight -> {
                assertThat(weight.signum()).isGreaterThanOrEqualTo(0);
                assertThat(weight.stripTrailingZeros().scale()).isLessThanOrEqualTo(12);
            });
            List<BigDecimal> plain = applicable.stream().map(WeightedItem::effectiveWeight).toList();
            if (!announced.equals(plain) && motor(applicable, plain).compareTo(grade.automaticGrade()) != 0) {
                shifted++;
            }
        }
        assertThat(shifted).as("the engineered half-cent ties exercised the shift").isPositive();
        assertThat(unreachable).as("the exact grade leaves no equal-score plan unreproducible").isZero();
        assertThat(equalTies).isEqualTo(500);
    }

    /** Equal scores on exact half-cent ties (x.xx5) with weights splitting into thirds or any evenly divisible parts. */
    private static void equalScoreTie(Random random, int round) {
        String[][] splits = {{"20", "20", "20", "40"}, {"10", "10", "10", "70"}, {"25", "25", "25", "25"},
                {"30", "30", "30", "10"}, {"1", "1", "1", "97"}, {"5", "5", "90"}};
        String[] split = splits[random.nextInt(splits.length)];
        BigDecimal tie = BigDecimal.valueOf(random.nextInt(10000) * 10L + 5, 3);
        List<BigDecimal> weights = weights(split);
        List<BigDecimal> scores = new ArrayList<>();
        for (int i = 0; i < weights.size(); i++) {
            scores.add(i < weights.size() - 1 ? tie : null);
        }
        CalculatedGrade grade = grade("50", weights, scores);
        var applicable = applicable(grade);
        List<BigDecimal> announced = AnnouncedPlanWeights.of(applicable, grade.automaticGrade());
        assertThat(sum(announced)).as("total, tie round %s", round).isEqualByComparingTo("100");
        assertThat(motor(applicable, announced)).as("motor grade, tie round %s", round)
                .isEqualByComparingTo(grade.automaticGrade());
        assertThat(grade.automaticGrade()).as("the exact tie rounds up, round %s", round)
                .isEqualByComparingTo(tie.setScale(2, RoundingMode.HALF_UP));
    }

    private static List<BigDecimal> randomWeights(Random random) {
        int count = 1 + random.nextInt(8);
        TreeSet<Integer> cuts = new TreeSet<>();
        while (cuts.size() < count - 1) {
            cuts.add(1 + random.nextInt(9999));
        }
        List<BigDecimal> weights = new ArrayList<>();
        int previous = 0;
        for (int cut : cuts) {
            weights.add(BigDecimal.valueOf(cut - previous, 2));
            previous = cut;
        }
        weights.add(BigDecimal.valueOf(10000 - previous, 2));
        return weights;
    }

    private static BigDecimal randomScore(Random random, boolean tieProne) {
        int mode = tieProne ? random.nextInt(2) : random.nextInt(4);
        return switch (mode) {
            case 0 -> BigDecimal.valueOf(random.nextInt(10001), 2);
            case 1 -> BigDecimal.valueOf(random.nextInt(2001) * 5L, 2);
            case 2 -> BigDecimal.valueOf(random.nextInt(101));
            default -> new BigDecimal(random.nextInt(100)).add(BigDecimal.valueOf(random.nextLong(1_000_000_000_000L), 12))
                    .setScale(random.nextInt(13), RoundingMode.HALF_UP);
        };
    }

    /** The real calculator over a plan with these weights; a null score means the item is not applicable. */
    private static CalculatedGrade grade(String threshold, List<BigDecimal> weights, List<BigDecimal> scores) {
        List<GradingPlan.Item> items = new ArrayList<>();
        List<GradingPlanItemResult> results = new ArrayList<>();
        for (int i = 0; i < weights.size(); i++) {
            String id = "item_" + i;
            items.add(new GradingPlan.Item(id, GradingPlan.Source.DETERMINISTIC, weights.get(i), 1, null));
            results.add(new GradingPlanItemResult(id, scores.get(i) == null ? GradingPlanItemResult.State.NOT_APPLICABLE
                    : GradingPlanItemResult.State.EVALUATED, scores.get(i)));
        }
        return new GradingPlanCalculator().calculate(new GradingPlan(new BigDecimal(threshold), items), results).orElseThrow();
    }

    private static List<WeightedItem> applicable(CalculatedGrade grade) {
        return grade.items().stream().filter(WeightedItem::applicable).toList();
    }

    /** Motor's formula, written independently of the production code: sum of score * weight / 100, HALF_UP to 2 decimals. */
    private static BigDecimal motor(List<WeightedItem> applicable, List<BigDecimal> weights) {
        BigDecimal total = BigDecimal.ZERO;
        for (int i = 0; i < weights.size(); i++) {
            total = total.add(applicable.get(i).score().multiply(weights.get(i)).divide(HUNDRED));
        }
        return total.setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal sum(List<BigDecimal> weights) {
        return weights.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static List<BigDecimal> weights(String... values) {
        return java.util.Arrays.stream(values).map(BigDecimal::new).toList();
    }

    private static List<BigDecimal> scores(String... values) {
        return java.util.Arrays.stream(values).map(value -> value == null ? null : new BigDecimal(value)).toList();
    }
}
