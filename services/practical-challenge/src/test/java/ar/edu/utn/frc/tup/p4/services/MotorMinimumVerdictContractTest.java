package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator.CalculatedGrade;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator.WeightedItem;
import ar.edu.utn.frc.tup.p4.exceptions.GradingPlanConflictException;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The announced minimum fact must be the one the resolved criteria describe. */
class MotorMinimumVerdictContractTest {

    private static final UUID RUN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private final MotorMinimumVerdictContract contract = new MotorMinimumVerdictContract();

    @Test
    void aCompleteResultWhoseCriteriaMeetTheirMinimaIsRepresentable() {
        var grade = grade("80", List.of(), item("tests", "60", "80"), item("quality", null, "100"));

        assertThatCode(() -> contract.requireCompatible("attempt", RUN, grade)).doesNotThrowAnyException();
    }

    @Test
    void aCriterionAboveItsMinimumThatIsAnnouncedAsFailedIsRejected() {
        var grade = grade("94.90", List.of("tests"), item("tests", "60", "49"), item("quality", null, "100"));

        assertThatCode(() -> contract.requireCompatible("attempt", RUN, grade)).doesNotThrowAnyException();

        var contradictory = grade("94.90", List.of(), item("tests", "60", "49"), item("quality", null, "100"));
        assertThatThrownBy(() -> contract.requireCompatible("attempt", RUN, contradictory))
                .isInstanceOf(GradingPlanConflictException.class);
    }

    @Test
    void equalityMeetsTheMinimumAndNeverBecomesAVeto() {
        var grade = grade("60", List.of(), item("tests", "60", "60"));

        assertThatCode(() -> contract.requireCompatible("attempt", RUN, grade)).doesNotThrowAnyException();
    }

    @Test
    void aNotApplicableCriterionDoesNotCountAsBelowItsMinimum() {
        var policy = new GradingPlan.Item("style", GradingPlan.Source.DETERMINISTIC, BigDecimal.valueOf(20), 1,
                new BigDecimal("90"));
        var notApplicable = new WeightedItem(policy, null, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, false);
        var grade = grade("80", List.of(), item("tests", "60", "80"), notApplicable);

        assertThatCode(() -> contract.requireCompatible("attempt", RUN, grade)).doesNotThrowAnyException();
    }

    @Test
    void anIncompleteResultCannotBeAnnounced() {
        assertThatThrownBy(() -> contract.requireCompatible("attempt", RUN,
                new CalculatedGrade(null, false, List.of(), List.of(item("tests", "60", "80")))))
                .isInstanceOf(GradingPlanConflictException.class);
        assertThatThrownBy(() -> contract.requireCompatible("attempt", RUN, null))
                .isInstanceOf(GradingPlanConflictException.class);
        assertThatThrownBy(() -> contract.requireCompatible(null, RUN, grade("80", List.of(), item("tests", null, "80"))))
                .isInstanceOf(GradingPlanConflictException.class);
    }

    private static CalculatedGrade grade(String automatic, List<String> failed, WeightedItem... items) {
        return new CalculatedGrade(new BigDecimal(automatic), failed.isEmpty(), failed, List.of(items));
    }

    private static WeightedItem item(String id, String minimum, String score) {
        var policy = new GradingPlan.Item(id, GradingPlan.Source.DETERMINISTIC, BigDecimal.valueOf(100), 1,
                minimum == null ? null : new BigDecimal(minimum));
        return new WeightedItem(policy, new BigDecimal(score), BigDecimal.valueOf(100), new BigDecimal(score), new BigDecimal(score), true);
    }
}
