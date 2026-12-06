package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * A small global grading plan for the tests of the plan retest: two deterministic criteria and one scored by
 * the AI evaluator, with weights that total 100.
 */
final class PlanRetestFixtures {

    /** Weight of the correctness dimension. */
    static final BigDecimal CORRECTNESS_WEIGHT = new BigDecimal("50");

    /** Weight of the catalog criterion. */
    static final BigDecimal NAMING_WEIGHT = new BigDecimal("20");

    /** Weight of the AI criterion. */
    static final BigDecimal DESIGN_WEIGHT = new BigDecimal("30");

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private PlanRetestFixtures() {
    }

    /**
     * The plan document.
     * @return the document
     */
    static GradingPlanDocument document() {
        return new GradingPlanDocument(1, ProgrammingLanguage.JAVA, new BigDecimal("60"), List.of(
                item("correctness", GradingPlan.Source.DETERMINISTIC, GradingPlanDocument.ReferenceType.DIMENSION,
                        "CORRECTNESS", CORRECTNESS_WEIGHT),
                item("naming", GradingPlan.Source.DETERMINISTIC, GradingPlanDocument.ReferenceType.CATALOG_CRITERION,
                        "clear_naming", NAMING_WEIGHT),
                item("design", GradingPlan.Source.NON_DETERMINISTIC, GradingPlanDocument.ReferenceType.LLM_CRITERION,
                        "design", DESIGN_WEIGHT)), List.of());
    }

    /**
     * The plan document as stored.
     * @return its JSON
     */
    static String json() {
        return JSON.writeValueAsString(document());
    }

    private static GradingPlanDocument.Item item(String id, GradingPlan.Source source,
            GradingPlanDocument.ReferenceType type, String reference, BigDecimal weight) {
        return new GradingPlanDocument.Item(id, source, type, reference, weight, 1, null,
                new GradingPlanDocument.Configuration(id, "Expectation of " + id, Map.of()));
    }
}
