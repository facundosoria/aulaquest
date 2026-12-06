package ar.edu.utn.frc.tup.p4.engine.completion;

import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.Verdict;
import ar.edu.utn.frc.tup.p4.engine.aggregation.QualityAggregator;
import ar.edu.utn.frc.tup.p4.engine.dimension.ComplexityEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.CorrectnessEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.dimension.EvaluationSource;
import ar.edu.utn.frc.tup.p4.engine.dimension.PerformanceEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.StyleEvaluator;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackGenerator;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfiles;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.ComponentOutcome;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EvaluationCompletionServiceTest {

    private final EvaluationCompletionService completion = new EvaluationCompletionService(
            new QualityAggregator(), new FeedbackGenerator(),
            List.of(new CorrectnessEvaluator(), new PerformanceEvaluator(),
                    new ComplexityEvaluator(), new StyleEvaluator()));

    @Test
    void sandboxWeightedScorePreventsAnIncompletePassedListFromApproving() {
        RunnerResult run = RunnerResult.fromSandbox(null, List.of(fastCase("reported", true)), BigDecimal.valueOf(25));

        EngineResult result = completion.complete(null, EvaluationProfiles.advanced(), run, 1);

        assertEquals(Verdict.NOT_PASSED, result.getVerdict());
        assertEquals(0, result.getQuality().compareTo(BigDecimal.valueOf(25)));
        assertTrue(result.getDimensionResults().stream().anyMatch(d -> d.getDimensionType() == DimensionType.PERFORMANCE
                && d.getState() == DimensionState.NOT_APPLICABLE && d.getWeight().signum() == 0));
    }

    @Test
    void sandboxTimeoutDoesNotGradePerformanceWithoutPerTestTiming() {
        RunnerResult run = RunnerResult.fromSandbox(null,
                List.of(CaseResult.builder().caseId("execution").timedOut(true).build()), BigDecimal.ZERO);

        EngineResult result = completion.complete(null, EvaluationProfiles.advanced(), run, 0);

        assertEquals(Verdict.NOT_PASSED, result.getVerdict());
        assertEquals(0, result.getQuality().signum());
        assertTrue(result.getDimensionResults().stream().anyMatch(d -> d.getDimensionType() == DimensionType.PERFORMANCE
                && d.getState() == DimensionState.NOT_APPLICABLE));
    }

    @Test
    void completesWithQualityAndVerdictWhenEveryCasePasses() {
        RunnerResult runnerResult = RunnerResult.of(null, List.of(fastCase("a", true), fastCase("b", true)));

        EngineResult result = completion.complete(cleanReport(), EvaluationProfiles.advanced(), runnerResult, 2);

        assertEquals(EngineResultStatus.COMPLETED, result.getStatus());
        assertEquals(Verdict.PASSED, result.getVerdict());
        assertEquals(0, result.getQuality().compareTo(BigDecimal.valueOf(100)));
        assertEquals(2, result.getTestsPassed());
        assertFalse(result.getFeedback().isEmpty());
    }

    @Test
    void correctnessUnderTheProfileMinimumCarriesTheGateNoteToTheFeedbackItems() {
        RunnerResult runnerResult = RunnerResult.of(null, List.of(fastCase("a", true), fastCase("b", false)));

        EngineResult result = completion.complete(cleanReport(), EvaluationProfiles.advanced(), runnerResult, 2);

        assertEquals(Verdict.NOT_PASSED, result.getVerdict());
        var gate = result.getFeedbackItems().stream().filter(item -> "CORRECTNESS_GATE".equals(item.category()))
                .findFirst().orElseThrow();
        assertEquals("feedback.correctnessGate", gate.messageKey());
        assertEquals("60", gate.messageArgs().get(1));
        assertTrue(result.getFeedbackItems().stream().noneMatch(item -> "STYLE_DEDUCTION".equals(item.category())));
    }

    @Test
    void completesAsNoCompileKeepingOnlyTheStaticDimensions() {
        RunnerResult runnerResult = RunnerResult.of("Main.java:1: error", List.of());

        EngineResult result = completion.complete(cleanReport(), EvaluationProfiles.advanced(), runnerResult, 2);

        assertEquals(EngineResultStatus.NO_COMPILE, result.getStatus());
        assertEquals("Main.java:1: error", result.getCompilationError());
        assertNull(result.getQuality());
        assertTrue(result.getDimensionResults().stream()
                .allMatch(dimension -> dimension.getSource() == EvaluationSource.STATIC));
    }

    @Test
    void noComponentCompiledClosesWithoutQualityAndStillExposesTheComponents() {
        ComponentOutcome api = new ComponentOutcome("api", "COMPLETED", ComponentOutcome.COMPILATION_FAILED,
                ComponentOutcome.REASON_COMPILATION_FAILED, BigDecimal.ZERO, BigDecimal.ZERO);
        RunnerResult run = RunnerResult.fromSandbox("The solution did not compile.", List.of(), BigDecimal.ZERO, List.of(),
                List.of(api));

        EngineResult result = completion.complete(cleanReport(), EvaluationProfiles.advanced(), run, 0);

        assertEquals(EngineResultStatus.NO_COMPILE, result.getStatus());
        assertEquals(Verdict.NOT_PASSED, result.getVerdict());
        assertNull(result.getQuality());
        var correctness = result.getDimensionResults().stream()
                .filter(dimension -> dimension.getDimensionType() == DimensionType.CORRECTNESS).findFirst().orElseThrow();
        assertEquals(DimensionState.COMPLETED, correctness.getState());
        assertEquals(0, correctness.getSubScore().signum());
        assertEquals(List.of(api), ar.edu.utn.frc.tup.p4.dtos.DimensionEvidence.of(DimensionType.CORRECTNESS, result)
                .forStudent().components());
    }

    @Test
    void pendingScoresTheStaticDimensionsAndLeavesTheSandboxOnesPending() {
        EngineResult result = completion.pending(cleanReport(), EvaluationProfiles.advanced(), 2);

        assertEquals(EngineResultStatus.PARTIAL_PENDING, result.getStatus());
        assertNull(result.getQuality());
        assertNull(result.getVerdict());
        assertNull(result.getTestsPassed());
        assertEquals(2, result.getTestsTotal());
        assertTrue(result.getDimensionResults().stream()
                .filter(dimension -> dimension.getSource() == EvaluationSource.SANDBOX)
                .allMatch(dimension -> dimension.getState() == DimensionState.PENDING_SANDBOX));
    }

    @Test
    void pendingWorksWithoutAStaticReport() {
        EngineResult result = completion.pending(null, EvaluationProfiles.advanced(), 1);

        assertEquals(EngineResultStatus.PARTIAL_PENDING, result.getStatus());
        assertTrue(result.getDimensionResults().stream()
                .filter(dimension -> dimension.getSource() == EvaluationSource.STATIC)
                .allMatch(dimension -> dimension.getState() == DimensionState.NOT_APPLICABLE));
    }

    private StaticAnalysisReport cleanReport() {
        return StaticAnalysisReport.builder()
                .complexityScore(BigDecimal.valueOf(100))
                .styleScore(BigDecimal.valueOf(100))
                .complexityFindings(List.of())
                .styleFindings(List.of())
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
