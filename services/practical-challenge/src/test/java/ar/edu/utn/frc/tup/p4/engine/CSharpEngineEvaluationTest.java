package ar.edu.utn.frc.tup.p4.engine;

import ar.edu.utn.frc.tup.p4.engine.aggregation.QualityAggregator;
import ar.edu.utn.frc.tup.p4.engine.completion.EvaluationCompletionService;
import ar.edu.utn.frc.tup.p4.engine.dimension.ComplexityEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.CorrectnessEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionResult;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.dimension.PerformanceEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.StyleEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dispatch.DispatchOutcome;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackGenerator;
import ar.edu.utn.frc.tup.p4.engine.profile.CSharpEvaluationPreset;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * One real C# attempt through the engine, using the starter and the reference solution of
 * {@code docs/integration/csharp-template}. It proves that a C# rubric can weigh complexity and style,
 * that Java is untouched, and that invalid C# leaves the static dimensions not applicable with a reason.
 */
class CSharpEngineEvaluationTest {

    private static final Path TEMPLATE = Path.of("docs/integration/csharp-template");
    private static final String SOLUTION_PATH = "src/Exercise/Solution.cs";

    @Test
    void theReferenceSolutionEarnsCorrectnessComplexityAndStyle() throws Exception {
        EngineResult result = evaluate(solutionFile("tests/reference/Solution.cs"), passingRun(2));

        assertThat(result.getStatus()).isEqualTo(EngineResultStatus.COMPLETED);
        assertThat(result.getVerdict()).isEqualTo(Verdict.PASSED);
        assertThat(result.getQuality()).isEqualByComparingTo(BigDecimal.valueOf(100));
        assertThat(result.getDimensionResults()).extracting(DimensionResult::getDimensionType)
                .containsExactly(DimensionType.CORRECTNESS, DimensionType.PERFORMANCE, DimensionType.COMPLEXITY,
                        DimensionType.STYLE);
        assertThat(stateOf(result, DimensionType.CORRECTNESS)).isEqualTo(DimensionState.COMPLETED);
        assertThat(stateOf(result, DimensionType.PERFORMANCE)).isEqualTo(DimensionState.NOT_APPLICABLE);
        assertThat(stateOf(result, DimensionType.COMPLEXITY)).isEqualTo(DimensionState.COMPLETED);
        assertThat(stateOf(result, DimensionType.STYLE)).isEqualTo(DimensionState.COMPLETED);
        StaticAnalysisReport report = result.getStaticReport();
        assertThat(report.getComplexityScore()).isEqualByComparingTo(BigDecimal.valueOf(100));
        assertThat(report.getStyleScore()).isEqualByComparingTo(BigDecimal.valueOf(100));
        assertThat(report.getCyclomaticComplexity()).isEqualTo(1);
        assertThat(report.getMaxNestingDepth()).isZero();
    }

    @Test
    void theStarterSolutionKeepsItsStaticBreakdownWhileCorrectnessCapsTheQuality() throws Exception {
        EngineResult result = evaluate(solutionFile(SOLUTION_PATH), failingRun(2));

        assertThat(result.getStatus()).isEqualTo(EngineResultStatus.COMPLETED);
        assertThat(result.getVerdict()).isEqualTo(Verdict.NOT_PASSED);
        assertThat(result.getQuality()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(stateOf(result, DimensionType.COMPLEXITY)).isEqualTo(DimensionState.COMPLETED);
        assertThat(stateOf(result, DimensionType.STYLE)).isEqualTo(DimensionState.COMPLETED);
        assertThat(subScoreOf(result, DimensionType.COMPLEXITY)).isEqualByComparingTo(BigDecimal.valueOf(100));
        assertThat(subScoreOf(result, DimensionType.STYLE)).isEqualByComparingTo(BigDecimal.valueOf(100));
    }

    @Test
    void invalidCSharpNeverThrowsAndLeavesTheStaticDimensionsNotApplicableWithAReason() {
        SourceFile broken = SourceFile.builder().path(SOLUTION_PATH)
                .content("public class Broken { public int Add(int left, int right) { return left +; } }")
                .build();
        EngineService engine = engineWith(RunnerResult.fromSandbox(null,
                List.of(caseResult("case-1", true), caseResult("case-2", false)), BigDecimal.valueOf(50)));

        EngineResult result = engine.evaluate("attempt-csharp-broken", List.of(broken), List.of(),
                CSharpEvaluationPreset.suggested());

        assertThat(result.getStatus()).isEqualTo(EngineResultStatus.COMPLETED);
        assertThat(stateOf(result, DimensionType.COMPLEXITY)).isEqualTo(DimensionState.NOT_APPLICABLE);
        assertThat(stateOf(result, DimensionType.STYLE)).isEqualTo(DimensionState.NOT_APPLICABLE);
        assertThat(result.getQuality()).isEqualByComparingTo(BigDecimal.valueOf(50));
        StaticAnalysisReport report = result.getStaticReport();
        assertThat(report.getUnavailableReason()).isNotBlank();
        assertThat(report.getComplexityScore()).isNull();
        assertThat(report.getStyleScore()).isNull();
        assertThat(result.getFeedback()).anySatisfy(message -> assertThat(message).contains("C#"));
    }

    private EngineResult evaluate(SourceFile source, RunnerResult runnerResult) {
        EngineService engine = engineWith(runnerResult);
        return engine.evaluate("attempt-csharp", List.of(source), List.of(),
                CSharpEvaluationPreset.suggested());
    }

    private static SourceFile solutionFile(String path) throws Exception {
        return SourceFile.builder().path(SOLUTION_PATH).content(Files.readString(TEMPLATE.resolve(path))).build();
    }

    private static EngineService engineWith(RunnerResult runnerResult) {
        return new EngineService(new StaticAnalyzerRegistry(), completion(),
                (key, files, testFiles, profile) -> DispatchOutcome.completed(runnerResult));
    }

    private static EvaluationCompletionService completion() {
        return new EvaluationCompletionService(new QualityAggregator(), new FeedbackGenerator(),
                List.of(new CorrectnessEvaluator(), new PerformanceEvaluator(), new ComplexityEvaluator(),
                        new StyleEvaluator()));
    }

    private static RunnerResult passingRun(int cases) {
        return RunnerResult.fromSandbox(null, caseResults(cases, true), BigDecimal.valueOf(100));
    }

    private static RunnerResult failingRun(int cases) {
        return RunnerResult.fromSandbox(null, caseResults(cases, false), BigDecimal.ZERO);
    }

    private static List<CaseResult> caseResults(int cases, boolean passed) {
        return java.util.stream.IntStream.range(0, cases)
                .mapToObj(index -> caseResult("case-" + index, passed)).toList();
    }

    private static CaseResult caseResult(String id, boolean passed) {
        return CaseResult.builder().caseId(id).passed(passed).executionTimeMs(1L).ramKb(1L).timedOut(false).build();
    }

    private static DimensionState stateOf(EngineResult result, DimensionType dimension) {
        return result.getDimensionResults().stream().filter(value -> value.getDimensionType() == dimension)
                .findFirst().orElseThrow().getState();
    }

    private static BigDecimal subScoreOf(EngineResult result, DimensionType dimension) {
        return result.getDimensionResults().stream().filter(value -> value.getDimensionType() == dimension)
                .findFirst().orElseThrow().getSubScore();
    }
}
