package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxGradingJobPayload;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultAdapter;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.ComponentOutcome;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.runner.SuiteOutcome;
import ar.edu.utn.frc.tup.p4.engine.runner.SuiteVisibility;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The retained outcome is rebuilt through the factory that owns the shape it was written with. */
class StoredRunnerResultTest {

    private static final String EXECUTION_ID = "550e8400-e29b-41d4-a716-446655440000";

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void aPlainRunKeepsItsCasesAfterTheRoundTrip() {
        RunnerResult original = RunnerResult.of(null, List.of(
                CaseResult.builder().caseId("c1").suite("s").passed(true).executionTimeMs(10).build(),
                CaseResult.builder().caseId("c2").suite("s").passed(false).executionTimeMs(20)
                        .errorMethod("solve").errorLine(7).build()));

        StoredRunnerResult stored = StoredRunnerResult.read(json.writeValueAsString(original)).orElseThrow();
        RunnerResult restored = stored.toRunnerResult().orElseThrow();

        assertThat(restored.getCases()).hasSize(2);
        assertThat(restored.getCases().get(1).getCaseId()).isEqualTo("c2");
        assertThat(restored.getCases().get(1).isPassed()).isFalse();
        assertThat(restored.getCases().get(1).getErrorMethod()).isEqualTo("solve");
        assertThat(restored.getCases().get(1).getErrorLine()).isEqualTo(7);
        assertThat(restored.isPerformanceApplicable()).isTrue();
        assertThat(restored.getMetrics().getAvgExecutionTimeMs())
                .isEqualByComparingTo(original.getMetrics().getAvgExecutionTimeMs());
    }

    @Test
    void theComponentsOfAMultiComponentRunSurviveTheRoundTrip() {
        ComponentOutcome api = new ComponentOutcome("api", "COMPLETED", ComponentOutcome.COMPILATION_OK, null,
                BigDecimal.TEN, BigDecimal.TEN);
        ComponentOutcome web = new ComponentOutcome("web", "COMPLETED", ComponentOutcome.COMPILATION_NO_HIDDEN_TESTS,
                ComponentOutcome.REASON_NO_HIDDEN_TESTS, BigDecimal.ZERO, BigDecimal.ZERO);
        RunnerResult original = RunnerResult.fromSandbox(null, List.of(CaseResult.builder().caseId("c").suite("s")
                .passed(true).build()), BigDecimal.TEN, List.of(new SuiteOutcome("s", SuiteVisibility.TESTS, true,
                        BigDecimal.TEN, BigDecimal.TEN, true, "api")), List.of(api, web));

        RunnerResult restored = StoredRunnerResult.read(json.writeValueAsString(original)).orElseThrow()
                .toRunnerResult().orElseThrow();

        assertThat(restored.getComponents()).hasSize(2);
        assertThat(restored.getComponents().get(1).compilationStatus())
                .isEqualTo(ComponentOutcome.COMPILATION_NO_HIDDEN_TESTS);
        assertThat(restored.getComponents().get(0).earned()).isEqualByComparingTo("10");
        assertThat(restored.getSuites().get(0).componentId()).isEqualTo("api");
    }

    @Test
    void attachingSuitesKeepsTheComponents() {
        ComponentOutcome api = new ComponentOutcome("api", "COMPLETED", ComponentOutcome.COMPILATION_OK, null,
                BigDecimal.TEN, BigDecimal.TEN);
        RunnerResult run = RunnerResult.fromSandbox(null, List.of(), BigDecimal.ZERO, List.of(), List.of(api));

        assertThat(run.withSuites(List.of()).getComponents()).containsExactly(api);
    }

    @Test
    void aStoredResultWithoutComponentsReadsAsARunWithoutComponents() {
        RunnerResult restored = StoredRunnerResult
                .read(json.writeValueAsString(RunnerResult.fromSandbox(null, List.of(), BigDecimal.ONE))).orElseThrow()
                .toRunnerResult().orElseThrow();

        assertThat(restored.getComponents()).isEmpty();
    }

    @Test
    void aCompilationFailureIsStillReadable() {
        StoredRunnerResult stored = StoredRunnerResult
                .read(json.writeValueAsString(RunnerResult.of("line 1: ';' expected", List.of()))).orElseThrow();

        assertThat(stored.toRunnerResult().orElseThrow().getCompilationError()).contains("';' expected");
    }

    @Test
    void aRealGradingJobResultKeepsItsWeightedScoreSuitesAndPerformanceFlag() {
        RunnerResult remote = gradingJobResult();

        StoredRunnerResult stored = StoredRunnerResult.read(json.writeValueAsString(remote)).orElseThrow();
        RunnerResult restored = stored.toRunnerResult().orElseThrow();

        assertThat(restored.isPerformanceApplicable()).as("a remote run never claims calibrated timing").isFalse();
        assertThat(restored.getCorrectnessScore()).isEqualByComparingTo(remote.getCorrectnessScore());
        assertThat(restored.getCases()).isEqualTo(remote.getCases());
        assertThat(restored.getSuites()).isEqualTo(remote.getSuites());
        assertThat(restored.getMetrics().getTimedOutCount()).isEqualTo(remote.getMetrics().getTimedOutCount());
    }

    @Test
    void aLocalRunWithSuitesKeepsThemWithoutClaimingARemoteScore() {
        RunnerResult local = RunnerResult.of(null, List.of(
                        CaseResult.builder().caseId("c1").suite("s").passed(true).build()))
                .withSuites(List.of(new SuiteOutcome("s", SuiteVisibility.TESTS, true, BigDecimal.TEN,
                        BigDecimal.TEN, true)));

        RunnerResult restored = StoredRunnerResult.read(json.writeValueAsString(local)).orElseThrow()
                .toRunnerResult().orElseThrow();

        assertThat(restored.isPerformanceApplicable()).isTrue();
        assertThat(restored.getCorrectnessScore()).isNull();
        assertThat(restored.getSuites()).isEqualTo(local.getSuites());
    }

    @Test
    void aContradictoryStoredShapeIsNeverRebuilt() {
        String calibratedWithAScore = "{\"compilationError\":null,\"cases\":[],\"metrics\":"
                + "{\"avgExecutionTimeMs\":null,\"avgRamKb\":null,\"timedOutCount\":0},"
                + "\"correctnessScore\":90,\"performanceApplicable\":true,\"suites\":[]}";

        assertThat(StoredRunnerResult.read(calibratedWithAScore).orElseThrow().toRunnerResult())
                .as("no factory writes calibrated timing together with a remote score").isEmpty();
    }

    @Test
    void absentOrUnreadableStoredContentIsNotAnOutcome() {
        assertThat(StoredRunnerResult.read(null)).isEmpty();
        assertThat(StoredRunnerResult.read("  ")).isEmpty();
        assertThat(StoredRunnerResult.read("{not json")).isEmpty();
    }

    /** The grading-job answer of the Sandbox, as the adapter really builds it. */
    private static RunnerResult gradingJobResult() {
        var body = SandboxGradingJobPayload.builder()
                .executionId(EXECUTION_ID)
                .status("COMPLETED")
                .score(new SandboxGradingJobPayload.ScorePayload(BigDecimal.ONE, BigDecimal.valueOf(4)))
                .suites(List.of(
                        SandboxGradingJobPayload.SuitePayload.builder().id("basicos").status("COMPLETED")
                                .passedTests(1).totalTests(1)
                                .score(new SandboxGradingJobPayload.ScorePayload(BigDecimal.ONE, BigDecimal.ONE))
                                .build(),
                        SandboxGradingJobPayload.SuitePayload.builder().id("bordes").status("COMPLETED")
                                .passedTests(1).totalTests(2).build()))
                .tests(List.of(
                        SandboxGradingJobPayload.TestPayload.builder().suite("basicos").className("ej4.BasicTest")
                                .methodName("sumaPositivos").status("PASSED").build(),
                        SandboxGradingJobPayload.TestPayload.builder().suite("bordes").className("ej4.BasicTest")
                                .methodName("sumaNegativos").status("FAILED").build()))
                .build();
        var result = new SandboxResultAdapter().toResultGradingJob(EXECUTION_ID, body).getRunnerResult();
        assertThat(result.getSuites()).hasSize(2);
        return result;
    }
}
