package ar.edu.utn.frc.tup.p4.engine.rubric.plan;

import org.junit.jupiter.api.Test;

import java.util.List;

import static ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan.Source.DETERMINISTIC;
import static ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan.Source.NON_DETERMINISTIC;
import static ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.EVALUATED;
import static ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.NOT_APPLICABLE;
import static ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanTest.decimal;
import static ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanTest.item;
import static ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanTest.result;
import static org.assertj.core.api.Assertions.assertThat;

class GradingPlanTypeGateTest {

    private final GradingPlanCalculator calculator = new GradingPlanCalculator();

    private GradingPlanCalculator.CalculatedGrade perfectHybridGrade() {
        var plan = new GradingPlan(decimal("70"), List.of(item("tests", DETERMINISTIC, "50", 100, "60"),
                item("complexity", DETERMINISTIC, "20", 50, null),
                item("design", NON_DETERMINISTIC, "30", 20, null)));
        return calculator.calculate(plan, List.of(result("tests", EVALUATED, "100"),
                result("complexity", EVALUATED, "100"), result("design", EVALUATED, "100"))).orElseThrow();
    }

    @Test
    void withoutARecordedGateTheCalculatedResultIsReturnedUntouched() {
        var calculated = perfectHybridGrade();

        var outcome = GradingPlanTypeGate.apply(calculated, null);

        assertThat(outcome.effective()).isSameAs(calculated);
        assertThat(outcome.explanatory()).isSameAs(calculated);
        assertThat(outcome.gateFailed()).isFalse();
    }

    @Test
    void aGateThatHeldReturnsTheCalculatedResultUntouched() {
        var calculated = perfectHybridGrade();

        var outcome = GradingPlanTypeGate.apply(calculated, true);

        assertThat(outcome.effective()).isSameAs(calculated);
        assertThat(outcome.gateFailed()).isFalse();
    }

    @Test
    void aFailedGateCannotBeCompensatedByAPerfectWeightedScoreOrAnLlmHundred() {
        var calculated = perfectHybridGrade();
        assertThat(calculated.automaticGrade()).isEqualTo(decimal("100.00"));

        var outcome = GradingPlanTypeGate.apply(calculated, false);

        assertThat(outcome.gateFailed()).isTrue();
        assertThat(outcome.effective().automaticGrade()).isEqualTo(decimal("0.00"));
        assertThat(outcome.effective().suggestedPass()).isFalse();
        assertThat(outcome.effective().items()).allSatisfy(value -> {
            assertThat(value.score()).isEqualByComparingTo("0");
            assertThat(value.contribution()).isEqualByComparingTo("0");
            assertThat(value.exactContribution()).isEqualByComparingTo("0");
        });
        assertThat(outcome.explanatory()).isSameAs(calculated);
        assertThat(outcome.explanatory().automaticGrade()).isEqualTo(decimal("100.00"));
    }

    @Test
    void theEffectiveResultKeepsThePlanOrderAndTheEffectiveWeightsSoMotorCanReproduceTheGrade() {
        var calculated = perfectHybridGrade();

        var effective = GradingPlanTypeGate.apply(calculated, false).effective();

        assertThat(effective.items()).extracting(value -> value.item().itemId())
                .containsExactly("tests", "complexity", "design");
        assertThat(effective.items()).extracting(GradingPlanCalculator.WeightedItem::effectiveWeight)
                .containsExactlyElementsOf(calculated.items().stream()
                        .map(GradingPlanCalculator.WeightedItem::effectiveWeight).toList());
    }

    @Test
    void theMinimaAreRecalculatedFromTheEffectiveScoresSoTheMinimumVerdictMatchesTheCriteria() {
        var effective = GradingPlanTypeGate.apply(perfectHybridGrade(), false).effective();

        assertThat(effective.failedMinimumItemIds()).containsExactly("tests");
    }

    @Test
    void aPlanWithoutAnyMinimumReportsNoFailedMinimumAndLeavesTheVetoToTheGateFlag() {
        var plan = new GradingPlan(decimal("70"), List.of(item("tests", DETERMINISTIC, "60", 100, null),
                item("design", NON_DETERMINISTIC, "40", 20, null)));
        var calculated = calculator.calculate(plan, List.of(result("tests", EVALUATED, "100"),
                result("design", EVALUATED, "100"))).orElseThrow();

        var outcome = GradingPlanTypeGate.apply(calculated, false);

        assertThat(outcome.effective().failedMinimumItemIds()).isEmpty();
        assertThat(outcome.effective().automaticGrade()).isEqualTo(decimal("0.00"));
        assertThat(outcome.gateFailed()).isTrue();
    }

    @Test
    void anLlmOnlyPlanCannotBypassTheGate() {
        var plan = new GradingPlan(decimal("70"), List.of(item("design", NON_DETERMINISTIC, "60", 20, null),
                item("clarity", NON_DETERMINISTIC, "40", 10, null)));
        var calculated = calculator.calculate(plan, List.of(result("design", EVALUATED, "100"),
                result("clarity", EVALUATED, "100"))).orElseThrow();

        var outcome = GradingPlanTypeGate.apply(calculated, false);

        assertThat(outcome.effective().automaticGrade()).isEqualTo(decimal("0.00"));
        assertThat(outcome.effective().suggestedPass()).isFalse();
    }

    @Test
    void aNotApplicableCriterionStaysOutOfTheEffectiveResult() {
        var plan = new GradingPlan(decimal("70"), List.of(item("tests", DETERMINISTIC, "70", 100, null),
                item("style", DETERMINISTIC, "30", 50, null)));
        var calculated = calculator.calculate(plan, List.of(result("tests", EVALUATED, "100"),
                result("style", NOT_APPLICABLE, null))).orElseThrow();

        var effective = GradingPlanTypeGate.apply(calculated, false).effective();

        assertThat(effective.items()).filteredOn(value -> !value.applicable())
                .extracting(value -> value.item().itemId()).containsExactly("style");
        assertThat(effective.items()).filteredOn(value -> value.applicable())
                .allSatisfy(value -> assertThat(value.score()).isEqualByComparingTo("0"));
    }
}
