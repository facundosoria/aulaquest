package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument.Configuration;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument.Item;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument.ReferenceType;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.services.GradingRecalculationCompatibility.Code;
import ar.edu.utn.frc.tup.p4.services.GradingRecalculationCompatibility.Problem;
import ar.edu.utn.frc.tup.p4.services.GradingRecalculationCompatibility.Snapshot;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Which target plan versions can recalculate attempts graded with an original version, without running anything.
 */
class GradingRecalculationCompatibilityTest {

    private static final String ADAPTER = "adapter-v1";
    private static final String LLM_ITEM = "llm-item";
    private static final UUID LLM_VERSION = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final UUID OTHER_LLM_VERSION = UUID.fromString("66666666-6666-6666-6666-666666666666");
    private static final BigDecimal PASSING = new BigDecimal("60.00");

    @Test
    void aWeightsOnlyChangeIsCompatible() {
        Snapshot original = snapshot(PASSING, List.of(deterministic("a", "50", null, "x"),
                deterministic("b", "50", null, "y")), ADAPTER, Map.of());
        Snapshot target = snapshot(PASSING, List.of(deterministic("a", "80", null, "x"),
                deterministic("b", "20", null, "y")), ADAPTER, Map.of());

        assertThat(GradingRecalculationCompatibility.check(original, target)).isEmpty();
    }

    @Test
    void aNewItemRequiresReEvaluationAndIsAProblem() {
        Snapshot original = snapshot(PASSING, List.of(deterministic("a", "100", null, "x")), ADAPTER, Map.of());
        Snapshot target = snapshot(PASSING, List.of(deterministic("a", "50", null, "x"),
                deterministic("c", "50", null, "z")), ADAPTER, Map.of());

        List<Problem> problems = GradingRecalculationCompatibility.check(original, target);

        assertThat(problems).extracting(Problem::code).containsExactly(Code.NEW_ITEM);
        assertThat(problems.get(0).itemId()).isEqualTo("c");
        assertThat(problems.get(0).message()).contains("requires re-evaluation");
    }

    @Test
    void aChangedConfigurationIsAProblem() {
        Snapshot original = snapshot(PASSING, List.of(deterministic("a", "100", null, "x")), ADAPTER, Map.of());
        Snapshot target = snapshot(PASSING, List.of(deterministic("a", "100", null, "other-params")), ADAPTER, Map.of());

        assertThat(GradingRecalculationCompatibility.check(original, target))
                .extracting(Problem::code).containsExactly(Code.CONFIGURATION_CHANGED);
    }

    @Test
    void aChangedReferenceIsAProblem() {
        Snapshot original = snapshot(PASSING, List.of(deterministic("a", "100", null, "x")), ADAPTER, Map.of());
        Snapshot target = snapshot(PASSING, List.of(deterministic("a", "100", null, "x", ReferenceType.CATALOG_CRITERION)),
                ADAPTER, Map.of());

        assertThat(GradingRecalculationCompatibility.check(original, target))
                .extracting(Problem::code).containsExactly(Code.REFERENCE_CHANGED);
    }

    @Test
    void aChangedAdapterPolicyIsAProblemForDeterministicItems() {
        Snapshot original = snapshot(PASSING, List.of(deterministic("a", "100", null, "x")), ADAPTER, Map.of());
        Snapshot target = snapshot(PASSING, List.of(deterministic("a", "100", null, "x")), "adapter-v2", Map.of());

        assertThat(GradingRecalculationCompatibility.check(original, target))
                .extracting(Problem::code).containsExactly(Code.ADAPTER_POLICY_CHANGED);
    }

    @Test
    void aChangedLlmVersionIsAProblem() {
        Snapshot original = snapshot(PASSING, List.of(llm(LLM_ITEM, "100")), ADAPTER,
                Map.of(LLM_ITEM, LLM_VERSION));
        Snapshot target = snapshot(PASSING, List.of(llm(LLM_ITEM, "100")), ADAPTER,
                Map.of(LLM_ITEM, OTHER_LLM_VERSION));

        assertThat(GradingRecalculationCompatibility.check(original, target))
                .extracting(Problem::code).containsExactly(Code.LLM_VERSION_CHANGED);
    }

    @Test
    void anUnchangedLlmVersionIsCompatible() {
        Snapshot original = snapshot(PASSING, List.of(llm(LLM_ITEM, "100")), ADAPTER, Map.of(LLM_ITEM, LLM_VERSION));
        Snapshot target = snapshot(PASSING, List.of(llm(LLM_ITEM, "100")), ADAPTER, Map.of(LLM_ITEM, LLM_VERSION));

        assertThat(GradingRecalculationCompatibility.check(original, target)).isEmpty();
    }

    @Test
    void aChangedMinimumIsAProblemWithItsPassFailMessage() {
        Snapshot original = snapshot(PASSING, List.of(deterministic("a", "100", null, "x")), ADAPTER, Map.of());
        Snapshot target = snapshot(PASSING, List.of(deterministic("a", "100", new BigDecimal("40"), "x")), ADAPTER,
                Map.of());

        List<Problem> problems = GradingRecalculationCompatibility.check(original, target);

        assertThat(problems).extracting(Problem::code).containsExactly(Code.MINIMUM_OR_THRESHOLD_CHANGED);
        assertThat(problems.get(0).message())
                .isEqualTo("minimum or passing threshold changed: Motor's grade-rectified event cannot carry a pass/fail change");
    }

    @Test
    void aChangedPassingThresholdIsAProblem() {
        Snapshot original = snapshot(PASSING, List.of(deterministic("a", "100", null, "x")), ADAPTER, Map.of());
        Snapshot target = snapshot(new BigDecimal("70.00"), List.of(deterministic("a", "100", null, "x")), ADAPTER,
                Map.of());

        assertThat(GradingRecalculationCompatibility.check(original, target))
                .extracting(Problem::code).containsExactly(Code.MINIMUM_OR_THRESHOLD_CHANGED);
    }

    @Test
    void aRemovedItemIsCompatible() {
        Snapshot original = snapshot(PASSING, List.of(deterministic("a", "50", null, "x"),
                deterministic("b", "50", null, "y")), ADAPTER, Map.of());
        Snapshot target = snapshot(PASSING, List.of(deterministic("a", "100", null, "x")), ADAPTER, Map.of());

        assertThat(GradingRecalculationCompatibility.check(original, target)).isEmpty();
    }

    private static Snapshot snapshot(BigDecimal threshold, List<Item> items, String adapter,
            Map<String, UUID> llmVersions) {
        return new Snapshot(new GradingPlanDocument(1, ProgrammingLanguage.JAVA, threshold, items, List.of()),
                adapter, llmVersions);
    }

    private static Item deterministic(String id, String weight, BigDecimal minimum, String params) {
        return deterministic(id, weight, minimum, params, ReferenceType.DIMENSION);
    }

    private static Item deterministic(String id, String weight, BigDecimal minimum, String params,
            ReferenceType refType) {
        Map<String, Object> values = Map.of("value", params);
        return new Item(id, GradingPlan.Source.DETERMINISTIC, refType, "ref-" + id, new BigDecimal(weight), 1,
                minimum, new Configuration("label", "description", values));
    }

    private static Item llm(String id, String weight) {
        return new Item(id, GradingPlan.Source.NON_DETERMINISTIC, ReferenceType.LLM_CRITERION, "llm-ref",
                new BigDecimal(weight), 2, null, new Configuration("label", "expectations", Map.of()));
    }
}
