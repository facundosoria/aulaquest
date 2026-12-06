package ar.edu.utn.frc.tup.p4.engine;

import ar.edu.utn.frc.tup.p4.engine.aggregation.QualityAggregator;
import ar.edu.utn.frc.tup.p4.engine.completion.EvaluationCompletionService;
import ar.edu.utn.frc.tup.p4.engine.dimension.ComplexityEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.CorrectnessEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.dimension.EvaluationSource;
import ar.edu.utn.frc.tup.p4.engine.dimension.PerformanceEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.StyleEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dispatch.DispatchOutcome;
import ar.edu.utn.frc.tup.p4.engine.dispatch.LocalSandboxDispatcher;
import ar.edu.utn.frc.tup.p4.engine.dispatch.SandboxDispatcher;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackGenerator;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfiles;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerClient;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.runner.StubRunnerClient;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EngineServiceTest {

    private static final String KEY = "attempt-1";

    @Test
    void scoresAllFourDimensionsAsCompletedForACorrectSolution() {
        EvaluationProfile profile = EvaluationProfiles.advanced();
        RunnerResult runnerResult = RunnerResult.of(null, List.of(
                fastCase("case-1", true), fastCase("case-2", true)));

        EngineResult result = engineWith(StubRunnerClient.returning(runnerResult))
                .evaluate(KEY, List.of(solutionFile()), testFiles(), profile);

        assertEquals(EngineResultStatus.COMPLETED, result.getStatus());
        assertEquals(Verdict.PASSED, result.getVerdict());
        assertEquals(0, result.getQuality().compareTo(BigDecimal.valueOf(100)));
        assertEquals(2, result.getTestsPassed());
        assertEquals(2, result.getTestsTotal());
        assertEquals(4, result.getDimensionResults().size());
        assertTrue(result.getDimensionResults().stream()
                .allMatch(dimension -> dimension.getState() == DimensionState.COMPLETED));
    }

    @Test
    void capsTheQualityWhenCorrectnessFallsBelowTheProfileThreshold() {
        EvaluationProfile profile = EvaluationProfiles.advanced();
        RunnerResult runnerResult = RunnerResult.of(null, List.of(
                fastCase("case-1", true), fastCase("case-2", false)));

        EngineResult result = engineWith(StubRunnerClient.returning(runnerResult))
                .evaluate(KEY, List.of(solutionFile()), testFiles(), profile);

        assertEquals(Verdict.NOT_PASSED, result.getVerdict());
        assertEquals(0, result.getQuality().compareTo(BigDecimal.valueOf(20)));
    }

    @Test
    void doesNotCompileWhenTheRunnerReportsAFailureAndSkipsTheDynamicDimensions() {
        EvaluationProfile profile = EvaluationProfiles.advanced();
        RunnerResult runnerResult = RunnerResult.of("Main.java:3: error: ';' expected", List.of());

        EngineResult result = engineWith(StubRunnerClient.returning(runnerResult))
                .evaluate(KEY, List.of(solutionFile()), testFiles(), profile);

        assertEquals(EngineResultStatus.NO_COMPILE, result.getStatus());
        assertEquals(Verdict.NOT_PASSED, result.getVerdict());
        assertNull(result.getQuality());
        assertNull(result.getTestsPassed());
        assertTrue(result.getCompilationError().contains("expected"));
        assertTrue(result.getDimensionResults().stream()
                .noneMatch(dimension -> dimension.getSource() == EvaluationSource.SANDBOX));
    }

    @Test
    void goesPartialPendingWhenTheSandboxIsDownAndKeepsTheStaticDimensions() {
        EvaluationProfile profile = EvaluationProfiles.advanced();

        EngineResult result = engineWith(StubRunnerClient.down("sandbox unreachable"))
                .evaluate(KEY, List.of(solutionFile()), testFiles(), profile);

        assertEquals(EngineResultStatus.PARTIAL_PENDING, result.getStatus());
        assertNull(result.getVerdict());
        assertNull(result.getQuality());
        assertNull(result.getTestsPassed());
        assertTrue(result.getDimensionResults().stream()
                .filter(dimension -> dimension.getSource() == EvaluationSource.SANDBOX)
                .allMatch(dimension -> dimension.getState() == DimensionState.PENDING_SANDBOX));
        assertTrue(result.getDimensionResults().stream()
                .filter(dimension -> dimension.getDimensionType() == DimensionType.COMPLEXITY)
                .allMatch(dimension -> dimension.getState() == DimensionState.COMPLETED));
    }

    @Test
    void marksComplexityAndStyleNotApplicableWhenNoAnalyzerAppliesAndRenormalizes() {
        EngineService engineWithoutAnalyzers = engineWith(new StaticAnalyzerRegistry(List.of()),
                StubRunnerClient.returning(RunnerResult.of(null, List.of(
                        fastCase("case-1", true), fastCase("case-2", true)))));

        EngineResult result = engineWithoutAnalyzers.evaluate(KEY, List.of(solutionFile()), testFiles(),
                EvaluationProfiles.advanced());

        assertTrue(result.getDimensionResults().stream()
                .filter(dimension -> dimension.getDimensionType() == DimensionType.COMPLEXITY
                        || dimension.getDimensionType() == DimensionType.STYLE)
                .allMatch(dimension -> dimension.getState() == DimensionState.NOT_APPLICABLE));
        assertEquals(0, result.getQuality().compareTo(BigDecimal.valueOf(100)));
    }

    @Test
    void staticPhaseReturnsNullWhenNoAnalyzerAppliesToTheLanguage() {
        EngineService engineWithoutAnalyzers = engineWith(new StaticAnalyzerRegistry(List.of()),
                StubRunnerClient.down("unused"));

        assertNull(engineWithoutAnalyzers.staticPhase(List.of(solutionFile()), EvaluationProfiles.advanced()));
    }

    @Test
    void staticPhaseAnalyzesTheSolutionWithoutTouchingTheSandbox() {
        StaticAnalysisReport report = engineWith(StubRunnerClient.down("must not be called"))
                .staticPhase(List.of(solutionFile()), EvaluationProfiles.advanced());

        assertNotNull(report);
    }

    @Test
    void handsTheSameSnapshotToTheStaticAnalysisAndToTheDispatcher() {
        List<SourceFile> snapshot = List.of(solutionFile());
        List<SourceFile>[] seenByDispatcher = newHolder();
        EngineService capturing = new EngineService(new StaticAnalyzerRegistry(), completion(),
                (key, files, testFiles, profile) -> {
                    seenByDispatcher[0] = files;
                    return DispatchOutcome.pending();
                });

        capturing.evaluate(KEY, snapshot, testFiles(), EvaluationProfiles.advanced());

        assertSame(snapshot, seenByDispatcher[0]);
    }

    @Test
    void handsTheCorrelationKeyToTheDispatcher() {
        String[] seen = new String[1];
        EngineService capturing = new EngineService(new StaticAnalyzerRegistry(), completion(),
                (key, files, testFiles, profile) -> {
                    seen[0] = key;
                    return DispatchOutcome.pending();
                });

        capturing.evaluate("attempt-42", List.of(solutionFile()), testFiles(), EvaluationProfiles.advanced());

        assertEquals("attempt-42", seen[0]);
    }

    @Test
    void evaluatingOnlyTheStaticPartLeavesTheSandboxDimensionsPendingAndDispatchesNothing() {
        EngineService neverDispatching = engineWith(StubRunnerClient.down("must not be called"));

        EngineResult result = neverDispatching.evaluateStatic(List.of(solutionFile()), EvaluationProfiles.advanced());

        assertEquals(EngineResultStatus.PARTIAL_PENDING, result.getStatus());
        assertEquals(0, result.getTestsTotal());
        assertTrue(result.getDimensionResults().stream()
                .filter(dimension -> dimension.getSource() == EvaluationSource.SANDBOX)
                .allMatch(dimension -> dimension.getState() == DimensionState.PENDING_SANDBOX));
        assertNotNull(result.getStaticReport());
    }

    @Test
    void dispatchingOnlyHandsOverTheSolutionWithoutTests() {
        String[] seen = new String[1];
        int[] testCount = {-1};
        EngineService capturing = new EngineService(new StaticAnalyzerRegistry(), completion(),
                (key, files, testFiles, profile) -> {
                    seen[0] = key;
                    testCount[0] = testFiles.size();
                    return DispatchOutcome.pending();
                });

        capturing.dispatchOnly("attempt-7", List.of(solutionFile()), EvaluationProfiles.advanced());

        assertEquals("attempt-7", seen[0]);
        assertEquals(0, testCount[0]);
    }

    @Test
    void knowsWhetherTheSandboxAnswersAsynchronously() {
        assertFalse(engineWith(StubRunnerClient.down("x")).isAsynchronous());
        assertTrue(new EngineService(new StaticAnalyzerRegistry(), completion(), new AsynchronousDispatcher()).isAsynchronous());
    }

    @SuppressWarnings("unchecked")
    private List<SourceFile>[] newHolder() {
        return new List[1];
    }

    private EngineService engineWith(RunnerClient runnerClient) {
        return engineWith(new StaticAnalyzerRegistry(), runnerClient);
    }

    private EngineService engineWith(StaticAnalyzerRegistry registry, RunnerClient runnerClient) {
        return new EngineService(registry, completion(), new LocalSandboxDispatcher(runnerClient));
    }

    private EvaluationCompletionService completion() {
        return new EvaluationCompletionService(new QualityAggregator(), new FeedbackGenerator(),
                List.of(new CorrectnessEvaluator(), new PerformanceEvaluator(),
                        new ComplexityEvaluator(), new StyleEvaluator()));
    }

    private static final class AsynchronousDispatcher implements SandboxDispatcher {

        @Override
        public DispatchOutcome dispatch(String key, List<SourceFile> files, List<FileContent> testFiles,
                EvaluationProfile profile) {
            return DispatchOutcome.pending();
        }

        @Override
        public boolean isAsynchronous() {
            return true;
        }
    }

    private List<FileContent> testFiles() {
        return List.of(
                FileContent.builder().path("src/test/java/SumaTest.java").content("class SumaTest {}").build());
    }

    private SourceFile solutionFile() {
        return SourceFile.builder()
                .path("Main.java")
                .content("""
                        public class Main {
                            public static int add(int first, int second) {
                                return first + second;
                            }
                        }
                        """)
                .build();
    }

    private CaseResult fastCase(String caseId, boolean passed) {
        return CaseResult.builder()
                .caseId(caseId)
                .passed(passed)
                .executionTimeMs(50)
                .ramKb(1024L)
                .timedOut(false)
                .build();
    }
}
