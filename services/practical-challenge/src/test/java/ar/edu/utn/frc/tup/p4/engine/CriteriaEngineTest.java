package ar.edu.utn.frc.tup.p4.engine;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaConfiguration;
import ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaEvaluator;
import ar.edu.utn.frc.tup.p4.criteria.model.Importance;
import ar.edu.utn.frc.tup.p4.criteria.model.PendingPolicy;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricDocument;
import ar.edu.utn.frc.tup.p4.dtos.DimensionEvidence;
import ar.edu.utn.frc.tup.p4.engine.aggregation.QualityAggregator;
import ar.edu.utn.frc.tup.p4.engine.completion.EvaluationCompletionService;
import ar.edu.utn.frc.tup.p4.engine.dimension.ComplexityEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.CorrectnessEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.CustomCriteriaEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionResult;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.dimension.PerformanceEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.StyleEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dispatch.LocalSandboxDispatcher;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackGenerator;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The criteria block inside the evaluation of a solution, for Java and JavaScript. */
class CriteriaEngineTest {

    private final CriteriaConfiguration config = new CriteriaConfiguration();
    private final EngineService engine = new EngineService(new StaticAnalyzerRegistry(),
            new EvaluationCompletionService(new QualityAggregator(), new FeedbackGenerator(),
                    List.of(new CorrectnessEvaluator(), new PerformanceEvaluator(), new ComplexityEvaluator(),
                            new StyleEvaluator(), new CustomCriteriaEvaluator())),
            new LocalSandboxDispatcher((files, tests, image) -> RunnerResult.of(null,
                    List.of(CaseResult.builder().caseId("a").passed(true).executionTimeMs(10).ramKb(10L).build()))),
            new CriteriaEvaluator(config.criteriaCatalog()));

    @Test
    void aJavaSolutionIsScoredOnTheCriteriaWithTheEvidenceOfEveryCriterion() {
        RubricDocument.Criteria criteria = new RubricDocument.Criteria(40, PendingPolicy.HOLD, List.of(
                item("short_functions", Importance.HIGH, Map.of("max_statements", 25, "max_nesting", 3,
                        "max_params", 4, "max_complexity", 10)),
                item("no_debug_code", Importance.LOW, Map.of("allow_in_main", true))));

        EngineResult result = engine.evaluate("attempt", List.of(
                SourceFile.builder().path("src/Calc.java").content("""
                        public class Calc {
                            public int sum(int first, int second, int third, int fourth, int fifth) {
                                return first + second + third + fourth + fifth;
                            }

                            public void log() {
                                System.out.println("debug");
                            }
                        }
                        """).build()), List.of(), profile(ProgrammingLanguage.JAVA, 60, 40, criteria));

        DimensionResult custom = dimension(result, DimensionType.CUSTOM_CRITERIA);
        assertThat(custom.getState()).isEqualTo(DimensionState.COMPLETED);
        // short_functions: 1 of 2 functions over the limit = 50; no_debug_code: 100 - 10 = 90; weights 75/25.
        assertThat(custom.getSubScore()).isEqualByComparingTo("60.00");
        assertThat(custom.getWeight()).isEqualByComparingTo("40.00");
        assertThat(result.getStatus()).isEqualTo(EngineResultStatus.COMPLETED);
        assertThat(result.getQuality()).isEqualByComparingTo("84.00");
        assertThat(result.getCriteriaReport().results()).extracting(r -> r.criterionId())
                .containsExactly("short_functions", "no_debug_code");
        DimensionEvidence evidence = DimensionEvidence.of(DimensionType.CUSTOM_CRITERIA, result);
        assertThat(evidence.findings()).hasSize(2);
        assertThat(evidence.findings().get(0)).contains("short_functions").contains("pmd 7.");
        assertThat(evidence.issues()).extracting(issue -> issue.category())
                .containsExactly("short_functions", "no_debug_code");
    }

    @Test
    void aJavaScriptSolutionKeepsCorrectnessAndAddsTheCriteria() {
        RubricDocument.Criteria criteria = new RubricDocument.Criteria(50, PendingPolicy.HOLD, List.of(
                item("no_debug_code", Importance.MEDIUM, Map.of("allow_in_main", true))));

        EngineResult result = engine.evaluate("attempt", List.of(
                SourceFile.builder().path("src/a.js").content("console.log('x');\nconsole.log('y');\n").build()),
                List.of(), profile(ProgrammingLanguage.JAVASCRIPT, 50, 50, criteria));

        assertThat(dimension(result, DimensionType.CUSTOM_CRITERIA).getSubScore()).isEqualByComparingTo("80.00");
        assertThat(dimension(result, DimensionType.COMPLEXITY).getState()).isEqualTo(DimensionState.NOT_APPLICABLE);
        // correctness 100 * 50% + criteria 80 * 50%
        assertThat(result.getQuality()).isEqualByComparingTo("90.00");
    }

    @Test
    void aRubricWithoutCriteriaIsEvaluatedExactlyAsBefore() {
        EngineResult result = engine.evaluate("attempt", List.of(
                SourceFile.builder().path("src/A.java").content("class A { }").build()), List.of(),
                profile(ProgrammingLanguage.JAVA, 100, 0, null));

        assertThat(result.getDimensionResults()).extracting(DimensionResult::getDimensionType)
                .containsExactly(DimensionType.CORRECTNESS, DimensionType.PERFORMANCE, DimensionType.COMPLEXITY,
                        DimensionType.STYLE);
        assertThat(result.getCriteriaReport()).isNull();
    }

    @Test
    void aPendingCriterionHoldsTheQualityInsteadOfScoringZero() {
        // PMD cannot run on this project (too many files), so the criterion is pending.
        java.util.List<SourceFile> files = new java.util.ArrayList<>();
        for (int index = 0; index <= 300; index++) {
            files.add(SourceFile.builder().path("F" + index + ".java").content("class F" + index
                    + " { void run() { } }").build());
        }
        RubricDocument.Criteria hold = new RubricDocument.Criteria(40, PendingPolicy.HOLD, List.of(
                item("short_functions", Importance.HIGH, Map.of("max_statements", 25, "max_nesting", 3,
                        "max_params", 4, "max_complexity", 10))));
        RubricDocument.Criteria exclude = new RubricDocument.Criteria(40, PendingPolicy.EXCLUDE,
                hold.items());

        EngineResult held = engine.evaluate("attempt", files, List.of(), profile(ProgrammingLanguage.JAVA, 60, 40,
                hold));
        EngineResult excluded = engine.evaluate("attempt", files, List.of(), profile(ProgrammingLanguage.JAVA, 60, 40,
                exclude));

        assertThat(dimension(held, DimensionType.CUSTOM_CRITERIA).getState()).isEqualTo(DimensionState.PENDING_REVIEW);
        assertThat(held.getQuality()).isNull();
        assertThat(held.getVerdict()).isNull();
        assertThat(dimension(excluded, DimensionType.CUSTOM_CRITERIA).getState())
                .isEqualTo(DimensionState.NOT_APPLICABLE);
        assertThat(excluded.getQuality()).isEqualByComparingTo("100.00");
    }

    private RubricDocument.Item item(String id, Importance importance, Map<String, Object> params) {
        return new RubricDocument.Item(id, true, importance, null, params);
    }

    private DimensionResult dimension(EngineResult result, DimensionType type) {
        return result.getDimensionResults().stream().filter(dimension -> dimension.getDimensionType() == type)
                .findFirst().orElseThrow();
    }

    private EvaluationProfile profile(ProgrammingLanguage language, int correctness, int block,
            RubricDocument.Criteria criteria) {
        EvaluationProfile.EvaluationProfileBuilder builder = EvaluationProfile.builder().id("p").version(1)
                .language(language).sandboxImageId("img").correctnessThreshold(BigDecimal.ZERO)
                .weight(DimensionType.CORRECTNESS, BigDecimal.valueOf(correctness))
                .weight(DimensionType.PERFORMANCE, BigDecimal.ZERO)
                .weight(DimensionType.COMPLEXITY, BigDecimal.ZERO)
                .weight(DimensionType.STYLE, BigDecimal.ZERO);
        if (criteria != null) {
            builder.weight(DimensionType.CUSTOM_CRITERIA, BigDecimal.valueOf(block)).criteria(criteria);
        }
        return builder.build();
    }
}
