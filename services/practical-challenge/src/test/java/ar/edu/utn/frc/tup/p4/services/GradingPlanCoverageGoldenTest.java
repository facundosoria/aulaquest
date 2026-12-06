package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog;
import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaConfiguration;
import ar.edu.utn.frc.tup.p4.criteria.golden.CoverageFixtures;
import ar.edu.utn.frc.tup.p4.criteria.golden.GoldenFiles;
import ar.edu.utn.frc.tup.p4.criteria.model.ParamSpec;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fija el plan de corrección con ítems del catálogo: el resultado de cada ítem, la nota, las contribuciones y el
 * texto que lee el alumno, para cada lenguaje, más la lectura de un {@link GradingPlanDocument} guardado. Es parte
 * de la red de seguridad de la cobertura de rúbricas: ningún bloque posterior puede cambiar estos archivos.
 */
class GradingPlanCoverageGoldenTest {

    /** Ítems del plan de ejemplo y su peso, que suma 100. */
    private static final Map<String, String> ITEMS = new LinkedHashMap<>();

    static {
        ITEMS.put("clear_naming", "15");
        ITEMS.put("no_dead_code", "15");
        ITEMS.put("no_debug_code", "15");
        ITEMS.put("short_functions", "15");
        ITEMS.put("error_handling", "15");
        ITEMS.put("no_duplicated_code", "15");
        ITEMS.put("project_structure", "10");
    }

    private static final RunnerResult COMPILED = RunnerResult.fromSandbox(null, List.of(), new BigDecimal("80"));

    private final CriteriaCatalog catalog = new CriteriaConfiguration().criteriaCatalog();

    private final GradingPlanDeterministicEvaluator evaluator =
            new GradingPlanDeterministicEvaluator(catalog, new StaticAnalyzerRegistry());

    @Test
    void thePlanKeepsItsItemsGradeAndStudentTextInEveryLanguage() {
        StringBuilder text = new StringBuilder();
        text.append(plan(ProgrammingLanguage.JAVA, CoverageFixtures.java(), ITEMS)).append('\n');
        text.append(plan(ProgrammingLanguage.CSHARP, CoverageFixtures.csharp(), ITEMS)).append('\n');
        text.append(plan(ProgrammingLanguage.JAVASCRIPT, CoverageFixtures.javascript(), ITEMS)).append('\n');
        text.append(plan(ProgrammingLanguage.TYPESCRIPT, CoverageFixtures.typescript(), ITEMS)).append('\n');
        Map<String, String> supportedInTypescript = new LinkedHashMap<>();
        supportedInTypescript.put("no_duplicated_code", "60");
        supportedInTypescript.put("project_structure", "40");
        text.append(plan(ProgrammingLanguage.TYPESCRIPT, CoverageFixtures.typescript(), supportedInTypescript));
        GoldenFiles.assertMatches("plan.txt", text.toString());
    }

    @Test
    void aStoredPlanDocumentIsReadAndWrittenBackWithoutDifferences() throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        String stored = resource("grading-plan-document-v1.json");

        GradingPlanDocument document = mapper.readValue(stored, GradingPlanDocument.class);
        JsonNode written = mapper.readTree(mapper.writeValueAsString(document));

        assertThat(written).isEqualTo(mapper.readTree(stored));
        assertThat(document.policy().items()).extracting(GradingPlan.Item::itemId)
                .containsExactly("tests", "naming", "functions");
    }

    private String plan(ProgrammingLanguage language, List<SourceFile> files, Map<String, String> weights) {
        List<GradingPlanDocument.Item> items = new ArrayList<>();
        int priority = 1;
        for (Map.Entry<String, String> entry : weights.entrySet()) {
            items.add(item(entry.getKey(), entry.getValue(), priority++));
        }
        GradingPlanDocument document = new GradingPlanDocument(1, language, new BigDecimal("60"), items, List.of());
        StringBuilder text = new StringBuilder("== plan ").append(language).append(" items=")
                .append(weights.keySet());
        List<GradingPlanItemResult> results = new ArrayList<>();
        for (GradingPlanDocument.Item item : items) {
            GradingPlanDeterministicEvaluator.Outcome outcome =
                    evaluator.evaluate(document, item.itemId(), files, COMPILED);
            text.append('\n').append(item.itemId()).append(" -> ").append(outcome);
            if (outcome instanceof GradingPlanDeterministicEvaluator.Accepted accepted) {
                text.append(" | feedback=").append(GradingPlanPublicationService.deterministicFeedback(accepted.score()));
            }
            results.add(result(item.itemId(), outcome));
        }
        Optional<GradingPlanCalculator.CalculatedGrade> grade =
                new GradingPlanCalculator().calculate(document.policy(), results);
        text.append('\n').append(grade.map(GradingPlanCoverageGoldenTest::describe).orElse("grade=none")).append('\n');
        return text.toString();
    }

    private GradingPlanDocument.Item item(String id, String weight, int priority) {
        Map<String, Object> params = new LinkedHashMap<>();
        for (ParamSpec spec : catalog.find(id).orElseThrow().descriptor().params()) {
            params.put(spec.id(), spec.defaultValue());
        }
        return new GradingPlanDocument.Item(id, GradingPlan.Source.DETERMINISTIC,
                GradingPlanDocument.ReferenceType.CATALOG_CRITERION, id, new BigDecimal(weight), priority, null,
                new GradingPlanDocument.Configuration(id, id, params));
    }

    private static GradingPlanItemResult result(String id, GradingPlanDeterministicEvaluator.Outcome outcome) {
        if (outcome instanceof GradingPlanDeterministicEvaluator.Accepted accepted) {
            return new GradingPlanItemResult(id, GradingPlanItemResult.State.EVALUATED, accepted.score());
        }
        if (outcome instanceof GradingPlanDeterministicEvaluator.NotApplicable) {
            return new GradingPlanItemResult(id, GradingPlanItemResult.State.NOT_APPLICABLE, null);
        }
        return new GradingPlanItemResult(id, GradingPlanItemResult.State.REVIEW_REQUIRED, null);
    }

    private static String describe(GradingPlanCalculator.CalculatedGrade grade) {
        StringBuilder text = new StringBuilder("grade=").append(grade.automaticGrade()).append(" pass=")
                .append(grade.suggestedPass()).append(" failedMinima=").append(grade.failedMinimumItemIds());
        for (GradingPlanCalculator.WeightedItem item : grade.items()) {
            text.append("\n  ").append(item.item().itemId()).append(" applicable=").append(item.applicable())
                    .append(" effective=").append(item.effectiveWeight())
                    .append(" contribution=").append(item.contribution());
        }
        return text.toString();
    }

    private static String resource(String name) throws IOException {
        try (InputStream stream = GradingPlanCoverageGoldenTest.class.getResourceAsStream("/golden/coverage/" + name)) {
            assertThat(stream).as("fixture " + name).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
