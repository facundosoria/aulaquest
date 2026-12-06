package ar.edu.utn.frc.tup.p4.wire;

import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanSimulationViews;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanTemplateViews;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.junit.jupiter.api.Test;

import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Every new authoring wire component declares its snake_case name explicitly. */
class GradingPlanWireContractTest {
    @Test
    void allOwnedPlanRecordsDeclareOnlySnakeCaseWireMembers() {
        for (var type : List.of(GradingPlanDocument.class, GradingPlanDocument.Item.class,
                GradingPlanDocument.Configuration.class, GradingPlanViews.WriteRequest.class,
                GradingPlanViews.Version.class, GradingPlanViews.Authoring.class, GradingPlanViews.Prompt.class,
                GradingPlanViews.Result.class, GradingPlanViews.ItemResult.class,
                GradingPlanSimulationViews.Request.class, GradingPlanSimulationViews.CaseInput.class,
                GradingPlanSimulationViews.ItemInput.class, GradingPlanSimulationViews.Response.class,
                GradingPlanSimulationViews.CaseResult.class, GradingPlanSimulationViews.ItemOutcome.class,
                GradingPlanTemplateViews.WriteRequest.class, GradingPlanTemplateViews.Template.class)) {
            assertThat(type.isRecord()).isTrue();
            for (var component : type.getRecordComponents()) {
                var annotation = component.getAccessor().getAnnotation(JsonProperty.class);
                assertThat(annotation).as("%s.%s", type.getSimpleName(), component.getName()).isNotNull();
                assertThat(annotation.value()).matches("[a-z][a-z0-9]*(?:_[a-z0-9]+)*");
            }
        }
    }

    @Test
    void notApplicableResultExposesEffectiveWeightAdditivelyAndKeepsTheOriginalWeight() {
        var plan = new GradingPlan(BigDecimal.ZERO, List.of(
                new GradingPlan.Item("tests", GradingPlan.Source.DETERMINISTIC, new BigDecimal("50"), 1, null),
                new GradingPlan.Item("style", GradingPlan.Source.DETERMINISTIC, new BigDecimal("20"), 1, null),
                new GradingPlan.Item("design", GradingPlan.Source.NON_DETERMINISTIC, new BigDecimal("30"), 1, null)));
        var grade = new GradingPlanCalculator().calculate(plan, List.of(
                new GradingPlanItemResult("tests", GradingPlanItemResult.State.EVALUATED, new BigDecimal("80")),
                new GradingPlanItemResult("style", GradingPlanItemResult.State.NOT_APPLICABLE, null),
                new GradingPlanItemResult("design", GradingPlanItemResult.State.EVALUATED, new BigDecimal("100")))).orElseThrow();

        var tree = JsonMapper.builder().build().valueToTree(GradingPlanViews.Result.from(UUID.randomUUID(), grade));

        assertThat(tree.at("/items/0/weight").decimalValue()).isEqualByComparingTo("50");
        assertThat(tree.at("/items/0/effective_weight").decimalValue()).isEqualByComparingTo("62.5");
        assertThat(tree.at("/items/0/not_applicable").asBoolean()).isFalse();
        assertThat(tree.at("/items/1/weight").decimalValue()).isEqualByComparingTo("20");
        assertThat(tree.at("/items/1/effective_weight").decimalValue()).isEqualByComparingTo("0");
        assertThat(tree.at("/items/1/not_applicable").asBoolean()).isTrue();
        assertThat(tree.at("/items/1/score").isNull()).isTrue();
    }
}
