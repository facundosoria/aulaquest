package ar.edu.utn.frc.tup.p4.engine.rubric.plan;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import static ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan.Source.DETERMINISTIC;
import static ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan.Source.NON_DETERMINISTIC;
import static ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.AI_PENDING;
import static ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.EVALUATED;
import static ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.NOT_APPLICABLE;
import static ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.RETRY_WAIT;
import static ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanTest.decimal;
import static ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanTest.item;
import static ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanTest.result;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GradingPlanCalculatorTest {
    private final GradingPlanCalculator calculator = new GradingPlanCalculator();

    @Test
    void combinesAllSourcesUsingGlobalWeightsRatherThanAnLlmSubtotal() {
        var plan = new GradingPlan(decimal("70"), List.of(item("tests", DETERMINISTIC, "50", 100, "60"),
                item("complexity", DETERMINISTIC, "20", 50, null),
                item("design", NON_DETERMINISTIC, "18", 20, "70"),
                item("clarity", NON_DETERMINISTIC, "12", 10, null)));
        var grade = calculator.calculate(plan, List.of(result("clarity", EVALUATED, "100"),
                result("design", EVALUATED, "80"), result("tests", EVALUATED, "80"),
                result("complexity", EVALUATED, "100"))).orElseThrow();

        assertThat(grade.automaticGrade()).isEqualTo(decimal("86.40"));
        assertThat(grade.suggestedPass()).isTrue();
        assertThat(grade.failedMinimumItemIds()).isEmpty();
        assertThat(grade.items()).extracting(value -> value.item().itemId())
                .containsExactly("tests", "complexity", "design", "clarity");
        assertThat(grade.items()).extracting(GradingPlanCalculator.WeightedItem::contribution)
                .containsExactly(decimal("40.00"), decimal("20.00"), decimal("14.40"), decimal("12.00"));
    }

    @Test
    void unmetMinimumDoesNotRemoveAnyOtherContributionOrReplaceTheirScoresWithZero() {
        var plan = new GradingPlan(decimal("70"), List.of(item("tests", DETERMINISTIC, "50", 100, "60"),
                item("design", NON_DETERMINISTIC, "30", 50, "70"),
                item("clarity", NON_DETERMINISTIC, "20", 10, null)));
        var grade = calculator.calculate(plan, List.of(result("tests", EVALUATED, "40"),
                result("design", EVALUATED, "100"), result("clarity", EVALUATED, "100"))).orElseThrow();

        assertThat(grade.automaticGrade()).isEqualTo(decimal("70.00"));
        assertThat(grade.suggestedPass()).isFalse();
        assertThat(grade.failedMinimumItemIds()).containsExactly("tests");
        assertThat(grade.items()).extracting(GradingPlanCalculator.WeightedItem::score)
                .containsExactly(decimal("40"), decimal("100"), decimal("100"));
    }

    @Test
    void highGradeCannotCompensateAnUnmetMinimumInTheLastTier() {
        var plan = new GradingPlan(decimal("70"), List.of(item("tests", DETERMINISTIC, "90", 100, null),
                item("design", NON_DETERMINISTIC, "10", 1, "50")));
        var grade = calculator.calculate(plan, List.of(result("tests", EVALUATED, "100"),
                result("design", EVALUATED, "49"))).orElseThrow();

        assertThat(grade.automaticGrade()).isEqualTo(decimal("94.90"));
        assertThat(grade.suggestedPass()).isFalse();
        assertThat(grade.failedMinimumItemIds()).containsExactly("design");
    }

    @Test
    void twoFiftyPercentItemsProduceOneEightyFiveRatherThanTheLlmNinety() {
        var plan = twoItems();
        assertThat(calculator.calculate(plan, List.of(result("tests", EVALUATED, "80"),
                result("design", EVALUATED, "90"))).orElseThrow().automaticGrade()).isEqualTo(decimal("85.00"));
    }

    @Test
    void minimumComparisonUsesUnroundedScoreNotContributionAndEqualityMeetsIt() {
        var plan = new GradingPlan(decimal("0"), List.of(item("tests", DETERMINISTIC, "10", 1, "60"),
                item("design", NON_DETERMINISTIC, "90", 1, "70")));
        var exact = calculator.calculate(plan, List.of(result("tests", EVALUATED, "60"),
                result("design", EVALUATED, "70"))).orElseThrow();
        var below = calculator.calculate(plan, List.of(result("tests", EVALUATED, "59.9999"),
                result("design", EVALUATED, "70"))).orElseThrow();

        assertThat(exact.suggestedPass()).isTrue();
        assertThat(exact.items().getFirst().contribution()).isEqualTo(decimal("6.00"));
        assertThat(below.automaticGrade()).isEqualTo(exact.automaticGrade());
        assertThat(below.suggestedPass()).isFalse();
    }

    @Test
    void passingThresholdUsesTheOnceRoundedGlobalGradeAndCannotBeReplacedByMinima() {
        var plan = new GradingPlan(decimal("70"), List.of(item("tests", DETERMINISTIC, "100", 1, "0")));
        assertThat(calculator.calculate(plan, List.of(result("tests", EVALUATED, "69.995")))
                .orElseThrow().suggestedPass()).isTrue();
        assertThat(calculator.calculate(plan, List.of(result("tests", EVALUATED, "69.994")))
                .orElseThrow().suggestedPass()).isFalse();
    }

    @Test
    void reconcilesDisplayedCentsByLargestRemainderAndLexicalIdentityWhileKeepingExactAudit() {
        var plan = new GradingPlan(decimal("0"), List.of(item("charlie", DETERMINISTIC, "33.34", 1, null),
                item("bravo", DETERMINISTIC, "33.33", 1, null), item("alpha", DETERMINISTIC, "33.33", 1, null)));
        var grade = calculator.calculate(plan, List.of(result("charlie", EVALUATED, "2"),
                result("bravo", EVALUATED, "2"), result("alpha", EVALUATED, "2"))).orElseThrow();

        assertThat(grade.automaticGrade()).isEqualTo(decimal("2.00"));
        assertThat(grade.items()).extracting(GradingPlanCalculator.WeightedItem::exactContribution)
                .containsExactly(decimal("0.6668"), decimal("0.6666"), decimal("0.6666"));
        assertThat(grade.items()).extracting(GradingPlanCalculator.WeightedItem::contribution)
                .containsExactly(decimal("0.67"), decimal("0.66"), decimal("0.67"));
        assertThat(grade.items().stream().map(GradingPlanCalculator.WeightedItem::contribution)
                .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualTo(grade.automaticGrade());
        assertThatThrownBy(() -> grade.items().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> grade.failedMinimumItemIds().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @ParameterizedTest
    @EnumSource(value = GradingPlanItemResult.State.class, names = {"EVALUATED", "NOT_APPLICABLE"}, mode = EnumSource.Mode.EXCLUDE)
    void everyUnresolvedStateBlocksFinalGradeAndVerdictRatherThanCreatingASubtotal(GradingPlanItemResult.State state) {
        assertThat(calculator.calculate(twoItems(), List.of(result("tests", EVALUATED, "100"),
                result("design", state, null)))).isEmpty();
        assertThatIllegalArgumentException().isThrownBy(() -> result("design", state, "0"));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"-0.01", "100.01"})
    void evaluatedStateRequiresActualScoreInRange(String score) {
        assertThatIllegalArgumentException().isThrownBy(() -> result("tests", EVALUATED, score));
    }

    @Test
    void llmScoresRemainIntegersButDeterministicScoresKeepTheirAcceptedPrecision() {
        assertThatIllegalArgumentException().isThrownBy(() -> calculator.calculate(twoItems(), List.of(
                result("tests", EVALUATED, "80.12345"), result("design", EVALUATED, "90.1"))));
        var grade = calculator.calculate(twoItems(), List.of(result("tests", EVALUATED, "80.12345"),
                result("design", EVALUATED, "90.000"))).orElseThrow();
        assertThat(grade.items().getFirst().score()).isEqualTo(decimal("80.12345"));
        assertThat(grade.items().getFirst().exactContribution()).isEqualByComparingTo("40.061725");
        assertThat(grade.automaticGrade()).isEqualTo(decimal("85.06"));
    }

    @Test
    void rejectsIncompleteDuplicateNullOrForeignResultsBeforeReturningPending() {
        var tests = result("tests", EVALUATED, "80");
        var pending = result("design", GradingPlanItemResult.State.WAITING_TIER, null);
        assertThatIllegalArgumentException().isThrownBy(() -> calculator.calculate(null, List.of(tests, pending)));
        assertThatIllegalArgumentException().isThrownBy(() -> calculator.calculate(twoItems(), null));
        assertThatIllegalArgumentException().isThrownBy(() -> calculator.calculate(twoItems(), List.of(tests)));
        assertThatIllegalArgumentException().isThrownBy(() -> calculator.calculate(twoItems(), List.of(tests, tests)));
        assertThatIllegalArgumentException().isThrownBy(() -> calculator.calculate(twoItems(), Arrays.asList(tests, null)));
        assertThatIllegalArgumentException().isThrownBy(() -> calculator.calculate(twoItems(), List.of(
                result("other", EVALUATED, "100"), pending)));
        assertThatIllegalArgumentException().isThrownBy(() -> result("tests", null, null));
        assertThatIllegalArgumentException().isThrownBy(() -> result(null, EVALUATED, "80"));
    }

    @Test
    void supportsDeterministicOnlyAndLlmOnlyPoliciesIncludingZeroAndHundred() {
        for (var source : GradingPlan.Source.values()) {
            var plan = new GradingPlan(decimal("100"), List.of(item("only", source, "100", 1, "100")));
            var zero = calculator.calculate(plan, List.of(result("only", EVALUATED, "0"))).orElseThrow();
            var full = calculator.calculate(plan, List.of(result("only", EVALUATED, "100"))).orElseThrow();
            assertThat(zero.automaticGrade()).isEqualTo(decimal("0.00"));
            assertThat(zero.suggestedPass()).isFalse();
            assertThat(full.automaticGrade()).isEqualTo(decimal("100.00"));
            assertThat(full.suggestedPass()).isTrue();
        }
    }

    @Test
    void notApplicableItemRedistributesItsWeightProportionallyAmongTheApplicableOnes() {
        var grade = calculator.calculate(fiftyTwentyThirty("0"), List.of(result("tests", EVALUATED, "80"),
                result("style", NOT_APPLICABLE, null), result("design", EVALUATED, "100"))).orElseThrow();

        assertThat(grade.automaticGrade()).isEqualTo(decimal("87.50"));
        assertThat(grade.items()).extracting(GradingPlanCalculator.WeightedItem::effectiveWeight)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(decimal("62.5"), decimal("0"), decimal("37.5"));
        assertThat(grade.items()).extracting(GradingPlanCalculator.WeightedItem::contribution)
                .containsExactly(decimal("50.00"), decimal("0.00"), decimal("37.50"));
        assertThat(grade.items().get(1).applicable()).isFalse();
        assertThat(grade.items().get(1).score()).isNull();
    }

    @Test
    void notApplicableItemsMinimumIsNotEnforcedButApplicableMinimaStillAre() {
        var plan = new GradingPlan(decimal("50"), List.of(item("tests", DETERMINISTIC, "50", 1, "60"),
                item("style", DETERMINISTIC, "20", 1, "90"), item("design", NON_DETERMINISTIC, "30", 1, null)));
        var skipped = calculator.calculate(plan, List.of(result("tests", EVALUATED, "60"),
                result("style", NOT_APPLICABLE, null), result("design", EVALUATED, "70"))).orElseThrow();
        var failed = calculator.calculate(plan, List.of(result("tests", EVALUATED, "59"),
                result("style", NOT_APPLICABLE, null), result("design", EVALUATED, "70"))).orElseThrow();

        assertThat(skipped.failedMinimumItemIds()).isEmpty();
        assertThat(skipped.suggestedPass()).isTrue();
        assertThat(failed.failedMinimumItemIds()).containsExactly("tests");
        assertThat(failed.suggestedPass()).isFalse();
    }

    @Test
    void tieWithThePassingThresholdStillApprovesAfterRedistribution() {
        var grade = calculator.calculate(fiftyTwentyThirty("87.50"), List.of(result("tests", EVALUATED, "80"),
                result("style", NOT_APPLICABLE, null), result("design", EVALUATED, "100"))).orElseThrow();
        assertThat(grade.automaticGrade()).isEqualTo(decimal("87.50"));
        assertThat(grade.suggestedPass()).isTrue();
    }

    @Test
    void redistributedContributionsStillSumExactlyToTheGradeToTheCent() {
        var plan = new GradingPlan(decimal("0"), List.of(item("alpha", DETERMINISTIC, "20", 1, null),
                item("bravo", DETERMINISTIC, "30", 1, null), item("charlie", DETERMINISTIC, "50", 1, null)));
        var grade = calculator.calculate(plan, List.of(result("alpha", EVALUATED, "1"),
                result("bravo", NOT_APPLICABLE, null), result("charlie", EVALUATED, "1"))).orElseThrow();

        assertThat(grade.automaticGrade()).isEqualTo(decimal("1.00"));
        assertThat(grade.items()).extracting(GradingPlanCalculator.WeightedItem::contribution)
                .containsExactly(decimal("0.29"), decimal("0.00"), decimal("0.71"));
        assertThat(grade.items().stream().map(GradingPlanCalculator.WeightedItem::contribution)
                .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualTo(grade.automaticGrade());
    }

    @Test
    void awkwardThirdsKeepContributionsSummingToTheGrade() {
        var plan = new GradingPlan(decimal("0"), List.of(item("a", DETERMINISTIC, "33.33", 1, null),
                item("b", DETERMINISTIC, "33.33", 1, null), item("c", DETERMINISTIC, "33.34", 1, null)));
        var grade = calculator.calculate(plan, List.of(result("a", EVALUATED, "77"),
                result("b", EVALUATED, "91"), result("c", NOT_APPLICABLE, null))).orElseThrow();

        assertThat(grade.automaticGrade()).isEqualTo(decimal("84.00"));
        assertThat(grade.items().stream().map(GradingPlanCalculator.WeightedItem::contribution)
                .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualTo(grade.automaticGrade());
    }

    @Test
    void everyItemNotApplicableInventsNoGrade() {
        assertThat(calculator.calculate(twoItems(), List.of(result("tests", NOT_APPLICABLE, null),
                result("design", NOT_APPLICABLE, null)))).isEmpty();
    }

    @Test
    void technicalWaitingNeverCountsAsNotApplicableNorAsZero() {
        assertThat(calculator.calculate(fiftyTwentyThirty("0"), List.of(result("tests", EVALUATED, "80"),
                result("style", NOT_APPLICABLE, null), result("design", RETRY_WAIT, null)))).isEmpty();
    }

    @Test
    void notApplicableItemCarriesNoScore() {
        assertThatIllegalArgumentException().isThrownBy(() -> result("tests", NOT_APPLICABLE, "0"));
    }

    @Test
    void notApplicableItemsAreFinishedForTierSchedulingButNotAskedForAgain() {
        var plan = fiftyTwentyThirty("0");
        assertThat(plan.nextTier(List.of(result("tests", EVALUATED, "80"), result("style", NOT_APPLICABLE, null),
                result("design", GradingPlanItemResult.State.READY, null)))).extracting(GradingPlan.Item::itemId)
                .containsExactly("design");
        assertThat(plan.nextTier(List.of(result("tests", EVALUATED, "80"), result("style", NOT_APPLICABLE, null),
                result("design", EVALUATED, "90")))).isEmpty();
    }

    @Test
    void theGradeIsTheExactWeightedSumNotTheSumOfRoundedContributions() {
        // 70.015 * 20 / 60 is 23.338333333333... per item: the rounded contributions add up to 70.014999999999,
        // but the exact grade is 70.015, a half-cent tie that rounds up.
        var plan = new GradingPlan(decimal("0"), List.of(item("a", DETERMINISTIC, "20", 1, null),
                item("b", DETERMINISTIC, "20", 1, null), item("c", DETERMINISTIC, "20", 1, null),
                item("d", DETERMINISTIC, "40", 1, null)));
        var grade = calculator.calculate(plan, List.of(result("a", EVALUATED, "70.015"), result("b", EVALUATED, "70.015"),
                result("c", EVALUATED, "70.015"), result("d", NOT_APPLICABLE, null))).orElseThrow();

        assertThat(grade.automaticGrade()).isEqualTo(decimal("70.02"));
        assertThat(grade.items().get(0).exactContribution()).isEqualTo(decimal("23.338333333333"));
        assertThat(grade.items().get(0).effectiveWeight()).isEqualTo(decimal("33.333333333333"));
    }

    @Test
    void theNotApplicableRedistributionKeepsTheExactTieThatTheRoundedContributionsMissed() {
        // (99.99 * 5) / 6 = 83.325 exactly.
        var plan = new GradingPlan(decimal("83.33"), List.of(item("a", DETERMINISTIC, "5", 1, null),
                item("b", DETERMINISTIC, "1", 1, null), item("c", DETERMINISTIC, "94", 1, null)));
        var grade = calculator.calculate(plan, List.of(result("a", EVALUATED, "99.99"), result("b", EVALUATED, "0"),
                result("c", NOT_APPLICABLE, null))).orElseThrow();

        assertThat(grade.automaticGrade()).isEqualTo(decimal("83.33"));
        assertThat(grade.suggestedPass()).isTrue();
    }

    @Test
    void aPendingAiItemLeavesTheProvisionalGradeLikeANotApplicableOne() {
        var plan = new GradingPlan(decimal("70"), List.of(item("tests", DETERMINISTIC, "60", 100, null),
                item("design", NON_DETERMINISTIC, "40", 50, null)));
        var grade = calculator.calculateProvisional(plan, List.of(result("tests", EVALUATED, "80"),
                result("design", AI_PENDING, null))).orElseThrow();

        assertThat(grade.automaticGrade()).isEqualTo(decimal("80.00"));
        assertThat(grade.items().get(1).applicable()).isFalse();
        assertThat(grade.items().get(0).effectiveWeight()).isEqualTo(decimal("100.000000000000"));
    }

    @Test
    void aPendingAiMinimumIsNotEnforcedInTheProvisionalGrade() {
        var plan = new GradingPlan(decimal("70"), List.of(item("tests", DETERMINISTIC, "60", 100, null),
                item("design", NON_DETERMINISTIC, "40", 50, "90")));
        var grade = calculator.calculateProvisional(plan, List.of(result("tests", EVALUATED, "80"),
                result("design", AI_PENDING, null))).orElseThrow();

        assertThat(grade.failedMinimumItemIds()).isEmpty();
        assertThat(grade.suggestedPass()).isTrue();
    }

    @Test
    void aPlanWhoseOnlyItemsArePendingHasNoProvisionalGrade() {
        var plan = new GradingPlan(decimal("70"), List.of(item("design", NON_DETERMINISTIC, "60", 50, null),
                item("clarity", NON_DETERMINISTIC, "40", 10, null)));

        assertThat(calculator.calculateProvisional(plan, List.of(result("design", AI_PENDING, null),
                result("clarity", AI_PENDING, null)))).isEmpty();
    }

    @Test
    void theProvisionalCalculationStillWaitsForAnyOtherUnresolvedItem() {
        var plan = new GradingPlan(decimal("70"), List.of(item("tests", DETERMINISTIC, "50", 100, null),
                item("style", DETERMINISTIC, "20", 100, null), item("design", NON_DETERMINISTIC, "30", 50, null)));

        assertThat(calculator.calculateProvisional(plan, List.of(result("tests", EVALUATED, "80"),
                result("style", RETRY_WAIT, null), result("design", AI_PENDING, null)))).isEmpty();
    }

    @Test
    void theFinalCalculationStillRefusesAPendingItem() {
        var plan = new GradingPlan(decimal("70"), List.of(item("tests", DETERMINISTIC, "60", 100, null),
                item("design", NON_DETERMINISTIC, "40", 50, null)));

        assertThat(calculator.calculate(plan, List.of(result("tests", EVALUATED, "80"),
                result("design", AI_PENDING, null)))).isEmpty();
    }

    private static GradingPlan fiftyTwentyThirty(String threshold) {
        return new GradingPlan(decimal(threshold), List.of(item("tests", DETERMINISTIC, "50", 3, null),
                item("style", DETERMINISTIC, "20", 2, "90"), item("design", NON_DETERMINISTIC, "30", 1, null)));
    }

    private static GradingPlan twoItems() {
        return new GradingPlan(decimal("70"), List.of(item("tests", DETERMINISTIC, "50", 100, null),
                item("design", NON_DETERMINISTIC, "50", 50, null)));
    }
}
