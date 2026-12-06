package ar.edu.utn.frc.tup.p4.support;

import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.aggregation.QualityAggregator;
import ar.edu.utn.frc.tup.p4.engine.completion.EvaluationCompletionService;
import ar.edu.utn.frc.tup.p4.engine.dimension.ComplexityEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.CorrectnessEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.PerformanceEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.StyleEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackGenerator;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSeverity;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSource;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;

import java.math.BigDecimal;
import java.util.List;

/**
 * Real engine results for the persistence tests, built by the real
 * finalizer so they have exactly the shape the engine produces.
 */
public final class EngineFixtures {

    /**
     * Complexity finding kept in the evidence of the complexity dimension.
     */
    public static final String COMPLEXITY_FINDING = "Method 'solve' nests 4 levels deep.";

    /**
     * Style finding kept in the evidence of the style dimension.
     */
    public static final String STYLE_FINDING = "Class 'main' does not follow the naming convention.";

    /**
     * Structured complexity finding, with its line and method.
     */
    public static final FeedbackItem COMPLEXITY_ISSUE = FeedbackItem.at(FeedbackSource.STATIC, "NESTING",
            FeedbackSeverity.WARNING, DimensionType.COMPLEXITY, new FeedbackItem.CodeLocation("Main.java", "solve", 12, null),
            COMPLEXITY_FINDING);

    /**
     * Structured style finding, with its line and method.
     */
    public static final FeedbackItem STYLE_ISSUE = FeedbackItem.at(FeedbackSource.STATIC, "NAMING",
            FeedbackSeverity.WARNING, DimensionType.STYLE, new FeedbackItem.CodeLocation("Main.java", null, 1, null),
            STYLE_FINDING);

    private static final EvaluationCompletionService COMPLETION = new EvaluationCompletionService(
            new QualityAggregator(), new FeedbackGenerator(),
            List.of(new CorrectnessEvaluator(), new PerformanceEvaluator(),
                    new ComplexityEvaluator(), new StyleEvaluator()));

    private EngineFixtures() {
    }

    public static StaticAnalysisReport staticReport() {
        return StaticAnalysisReport.builder()
                .complexityScore(BigDecimal.valueOf(80).setScale(2))
                .styleScore(BigDecimal.valueOf(70).setScale(2))
                .complexityFindings(List.of(COMPLEXITY_FINDING))
                .styleFindings(List.of(STYLE_FINDING))
                .complexityIssues(List.of(COMPLEXITY_ISSUE))
                .styleIssues(List.of(STYLE_ISSUE))
                .build();
    }

    public static RunnerResult twoPassingCases() {
        return RunnerResult.of(null, List.of(aCase("case-1", true, false), aCase("case-2", true, false)));
    }

    public static CaseResult aCase(String caseId, boolean passed, boolean timedOut) {
        return CaseResult.builder()
                .caseId(caseId)
                .passed(passed)
                .executionTimeMs(50)
                .ramKb(1024L)
                .timedOut(timedOut)
                .build();
    }

    public static EngineResult completed(EvaluationProfile profile) {
        return COMPLETION.complete(staticReport(), profile, twoPassingCases(), 2);
    }

    public static EngineResult noCompile(EvaluationProfile profile) {
        return COMPLETION.complete(staticReport(), profile, RunnerResult.of("Main.java:3: error", List.of()), 2);
    }

    public static EngineResult pending(EvaluationProfile profile) {
        return COMPLETION.pending(staticReport(), profile, 2);
    }
}
