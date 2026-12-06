package ar.edu.utn.frc.tup.p4.engine.rubric.plan;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan.Source.DETERMINISTIC;
import static ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan.Source.NON_DETERMINISTIC;
import static ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.EVALUATED;
import static ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.WAITING_TIER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GradingPlanTest {
    @Test
    void oneGlobalWeightPoolAcceptsSeveralIndividuallyConfiguredLlmCriteria() {
        var plan = new GradingPlan(decimal("70"), List.of(
                item("tests", DETERMINISTIC, "50", 100, "60"),
                item("complexity", DETERMINISTIC, "20", 50, null),
                item("design", NON_DETERMINISTIC, "20", 30, "70"),
                item("clarity", NON_DETERMINISTIC, "10", 10, null)));

        assertThat(plan.items()).hasSize(4);
        assertThat(plan.items()).extracting(GradingPlan.Item::weight)
                .containsExactly(decimal("50"), decimal("20"), decimal("20"), decimal("10"));
    }

    @Test
    void ordersAllItemsByDescendingPriorityWithStableTiesWithoutChangingAuthoringOrder() {
        var items = new ArrayList<>(List.of(item("clarity", NON_DETERMINISTIC, "10", 20, null),
                item("tests", DETERMINISTIC, "50", 100, "60"),
                item("design", NON_DETERMINISTIC, "40", 20, "70")));
        var plan = new GradingPlan(decimal("70"), items);
        items.clear();

        assertThat(plan.items()).extracting(GradingPlan.Item::itemId).containsExactly("clarity", "tests", "design");
        assertThat(plan.executionOrder()).extracting(GradingPlan.Item::itemId).containsExactly("tests", "clarity", "design");
        assertThatThrownBy(() -> plan.items().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> plan.executionOrder().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void failedMinimumStillEnablesTheEntireNextTierRatherThanSkippingAnyItem() {
        var plan = new GradingPlan(decimal("70"), List.of(item("tests", DETERMINISTIC, "50", 100, "60"),
                item("design", NON_DETERMINISTIC, "30", 50, "70"),
                item("clarity", NON_DETERMINISTIC, "20", 50, null)));
        var results = List.of(result("tests", EVALUATED, "40"), result("design", WAITING_TIER, null),
                result("clarity", WAITING_TIER, null));

        assertThat(plan.nextTier(results)).extracting(GradingPlan.Item::itemId).containsExactly("clarity", "design");
        assertThat(plan.nextTier(List.of(result("tests", EVALUATED, "40"), result("design", EVALUATED, "30"),
                result("clarity", WAITING_TIER, null)))).extracting(GradingPlan.Item::itemId).containsExactly("clarity");
        assertThat(plan.nextTier(List.of(result("tests", EVALUATED, "40"), result("design", EVALUATED, "30"),
                result("clarity", EVALUATED, "100")))).isEmpty();
    }

    @Test
    void unresolvedHigherTierCannotBeBypassedAndSameTierItemsDoNotGateEachOther() {
        var plan = new GradingPlan(decimal("70"), List.of(item("tests", DETERMINISTIC, "50", 100, "60"),
                item("design", NON_DETERMINISTIC, "30", 100, "70"),
                item("clarity", NON_DETERMINISTIC, "20", 50, null)));

        assertThat(plan.nextTier(List.of(result("tests", EVALUATED, "0"),
                result("design", GradingPlanItemResult.State.REVIEW_REQUIRED, null), result("clarity", WAITING_TIER, null))))
                .extracting(GradingPlan.Item::itemId).containsExactly("design");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "Tests", "two-words", "_id", "id__x", "secret private input"})
    void rejectsInvalidLogicalIdentifiersWithoutEchoingInput(String id) {
        assertThatIllegalArgumentException().isThrownBy(() -> item(id, DETERMINISTIC, "100", 1, null))
                .withMessage("Plan item identifiers must use lowercase snake_case");
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0.01", "100.01", "0.001"})
    void rejectsInvalidThresholdsWeightsAndMinima(String value) {
        assertThatIllegalArgumentException().isThrownBy(() ->
                new GradingPlan(decimal(value), List.of(item("tests", DETERMINISTIC, "100", 1, null))));
        assertThatIllegalArgumentException().isThrownBy(() -> item("tests", DETERMINISTIC, value, 1, null));
        assertThatIllegalArgumentException().isThrownBy(() -> item("tests", DETERMINISTIC, "100", 1, value));
    }

    @Test
    void allowsInclusiveThresholdAndMinimumBoundariesAndNumericallyEquivalentPrecision() {
        var item = item("tests", DETERMINISTIC, "100.000", Integer.MAX_VALUE, "0.000");
        assertThat(new GradingPlan(BigDecimal.ZERO, List.of(item)).passingThreshold()).isZero();
        assertThat(new GradingPlan(decimal("100.00"), List.of(item)).passingThreshold()).isEqualByComparingTo("100");
        assertThat(item("design", NON_DETERMINISTIC, "0.01", 1, "100").minimum()).isEqualByComparingTo("100");
    }

    @Test
    void rejectsMissingOrInvalidItemsAndSeparateHundredPercentPools() {
        var item = item("tests", DETERMINISTIC, "100", 1, null);
        assertThatIllegalArgumentException().isThrownBy(() -> new GradingPlan(null, List.of(item)));
        assertThatIllegalArgumentException().isThrownBy(() -> new GradingPlan(decimal("70"), null));
        assertThatIllegalArgumentException().isThrownBy(() -> new GradingPlan(decimal("70"), List.of()));
        assertThatIllegalArgumentException().isThrownBy(() -> new GradingPlan(decimal("70"), Arrays.asList(item, null)));
        assertThatIllegalArgumentException().isThrownBy(() -> new GradingPlan(decimal("70"), List.of(item, item)));
        assertThatIllegalArgumentException().isThrownBy(() -> new GradingPlan(decimal("70"), List.of(item,
                item("design", NON_DETERMINISTIC, "100", 1, null))));
        assertThatIllegalArgumentException().isThrownBy(() -> new GradingPlan(decimal("70"), List.of(
                item("tests", DETERMINISTIC, "99.99", 1, null))));
        assertThatIllegalArgumentException().isThrownBy(() -> item("tests", null, "100", 1, null));
        assertThatIllegalArgumentException().isThrownBy(() -> item("tests", DETERMINISTIC, "0", 1, null));
        assertThatIllegalArgumentException().isThrownBy(() -> item("tests", DETERMINISTIC, null, 1, null));
        assertThatIllegalArgumentException().isThrownBy(() -> item("tests", DETERMINISTIC, "100", 0, null));
        assertThatIllegalArgumentException().isThrownBy(() -> item("tests", DETERMINISTIC, "100", -1, null));
    }

    static GradingPlan.Item item(String id, GradingPlan.Source source, String weight, int priority, String minimum) {
        return new GradingPlan.Item(id, source, decimal(weight), priority, decimal(minimum));
    }

    static GradingPlanItemResult result(String id, GradingPlanItemResult.State state, String score) {
        return new GradingPlanItemResult(id, state, decimal(score));
    }

    static BigDecimal decimal(String value) {
        return value == null ? null : new BigDecimal(value);
    }
}
