package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.entities.ExecutionEntity;
import ar.edu.utn.frc.tup.p4.entities.TestExecutionEntity;
import ar.edu.utn.frc.tup.p4.enums.ExecutionStatus;
import ar.edu.utn.frc.tup.p4.support.EngineFixtures;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** How runner results are applied to, retained on and cleared from an execution, and how case ids are split. */
class ExecutionMapperLifecycleTest {

    private final ExecutionMapper mapper = new ExecutionMapper();

    @Test
    void appliesARunnerResultAsDoneWithItsMetricsAndTheSandboxIdAndRetainsTheOutcome() {
        ExecutionEntity execution = ExecutionEntity.builder().status(ExecutionStatus.WAITING).build();

        mapper.applyRunnerResult(execution, EngineFixtures.twoPassingCases(), "sandbox-9");

        assertThat(execution.getStatus()).isEqualTo(ExecutionStatus.DONE);
        assertThat(execution.getRamUsage()).isEqualTo(1024L);
        assertThat(execution.getExecutionTime()).isEqualTo(50L);
        assertThat(execution.getSandboxExecutionId()).isEqualTo("sandbox-9");
        assertThat(execution.getRunnerResult()).contains("case-1");
    }

    @Test
    void keepsTheRecordedSandboxIdWhenTheResultCarriesNone() {
        ExecutionEntity execution = ExecutionEntity.builder().status(ExecutionStatus.WAITING).build();
        execution.recordSandboxExecutionId("earlier");

        mapper.applyRunnerResult(execution, EngineFixtures.twoPassingCases(), null);

        assertThat(execution.getSandboxExecutionId()).isEqualTo("earlier");
    }

    @Test
    void appliesAResultWithoutCasesAsDoneWithoutMetrics() {
        ExecutionEntity execution = ExecutionEntity.builder().status(ExecutionStatus.WAITING).build();

        mapper.applyRunnerResult(execution, RunnerResult.of("error", List.of()), null);

        assertThat(execution.getStatus()).isEqualTo(ExecutionStatus.DONE);
        assertThat(execution.getRamUsage()).isNull();
        assertThat(execution.getExecutionTime()).isNull();
    }

    @Test
    void roundsTheAveragedMetricsHalfUp() {
        RunnerResult result = RunnerResult.of(null, List.of(
                caseWith("a", 1022L, 10), caseWith("b", 1023L, 11)));

        ExecutionEntity execution = mapper.toExecution(null, result, Instant.now());

        assertThat(execution.getRamUsage()).isEqualTo(1023L);
        assertThat(execution.getExecutionTime()).isEqualTo(11L);
    }

    @Test
    void aSingleCaseAlreadyCountsAsHavingCases() {
        ExecutionEntity execution = mapper.toExecution(null,
                RunnerResult.of(null, List.of(EngineFixtures.aCase("only", true, false))), Instant.now());

        assertThat(execution.getRamUsage()).isEqualTo(1024L);
        assertThat(execution.getExecutionTime()).isEqualTo(50L);
    }

    @Test
    void retainsTheOutcomeOnlyOnceAndNeverForMissingArguments() {
        ExecutionEntity execution = ExecutionEntity.builder().build();
        RunnerResult result = EngineFixtures.twoPassingCases();

        assertThat(mapper.retainRunnerResult(null, result)).isFalse();
        assertThat(mapper.retainRunnerResult(execution, null)).isFalse();
        assertThat(mapper.retainRunnerResult(execution, result)).isTrue();
        assertThat(mapper.retainRunnerResult(execution, result)).isFalse();
    }

    @Test
    void closesAnExecutionAsDoneAndReopensItAsWaitingClearingTheMetrics() {
        ExecutionEntity execution = ExecutionEntity.builder().status(ExecutionStatus.WAITING).build();
        execution.applyResult(ExecutionStatus.WAITING, 5L, 6L);

        mapper.closeNotGraded(execution);
        assertThat(execution.getStatus()).isEqualTo(ExecutionStatus.DONE);
        assertThat(execution.getRamUsage()).isNull();
        assertThat(execution.getExecutionTime()).isNull();

        execution.applyResult(ExecutionStatus.DONE, 5L, 6L);
        mapper.reopen(execution);
        assertThat(execution.getStatus()).isEqualTo(ExecutionStatus.WAITING);
        assertThat(execution.getRamUsage()).isNull();
        assertThat(execution.getExecutionTime()).isNull();
    }

    @Test
    void ignoresAMissingExecutionWhenClosingOrReopening() {
        mapper.closeNotGraded(null);
        mapper.reopen(null);
    }

    @Test
    void splitsACaseIdAtItsLastHashIntoClassAndMethod() {
        TestExecutionEntity test = single("pkg.Cls#method");
        TestExecutionEntity nested = single("a#b#c");
        TestExecutionEntity plain = single("just-a-method");

        assertThat(test.getTestClassname()).isEqualTo("pkg.Cls");
        assertThat(test.getTestMethod()).isEqualTo("method");
        assertThat(test.getFailureMessage()).isNull();
        assertThat(nested.getTestClassname()).isEqualTo("a#b");
        assertThat(nested.getTestMethod()).isEqualTo("c");
        assertThat(plain.getTestClassname()).isNull();
        assertThat(plain.getTestMethod()).isEqualTo("just-a-method");
    }

    @Test
    void mentionsTheFullCaseIdWhenEitherTheClassOrTheMethodHadToBeShortened() {
        String longPart = "z".repeat(ExecutionMapper.TEST_METHOD_LENGTH + 1);

        TestExecutionEntity longClass = single(longPart + "#short");
        TestExecutionEntity longMethod = single("Short#" + longPart);
        TestExecutionEntity exact = single("c".repeat(ExecutionMapper.TEST_METHOD_LENGTH) + "#"
                + "m".repeat(ExecutionMapper.TEST_METHOD_LENGTH));

        assertThat(longClass.getTestClassname()).hasSize(ExecutionMapper.TEST_METHOD_LENGTH);
        assertThat(longClass.getFailureMessage()).isEqualTo("caseId: " + longPart + "#short");
        assertThat(longMethod.getTestMethod()).hasSize(ExecutionMapper.TEST_METHOD_LENGTH);
        assertThat(longMethod.getFailureMessage()).isEqualTo("caseId: Short#" + longPart);
        assertThat(exact.getFailureMessage()).isNull();
    }

    @Test
    void joinsTheCaseIdAndTheMismatchMessageWhenBothApply() {
        String longId = "x".repeat(ExecutionMapper.TEST_METHOD_LENGTH + 5);
        RunnerResult result = RunnerResult.of(null, List.of(EngineFixtures.aCase(longId, false, false)));

        TestExecutionEntity test = mapper.toTestExecutions(null, result).get(0);

        assertThat(test.getFailureMessage())
                .isEqualTo("caseId: " + longId + " The output did not match the expected one.");
    }

    private TestExecutionEntity single(String caseId) {
        return mapper.toTestExecutions(null, RunnerResult.of(null,
                List.of(EngineFixtures.aCase(caseId, true, false)))).get(0);
    }

    private static CaseResult caseWith(String id, long ramKb, long timeMs) {
        return CaseResult.builder().caseId(id).passed(true).executionTimeMs(timeMs).ramKb(ramKb)
                .timedOut(false).build();
    }
}
