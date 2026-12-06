package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.entities.ExecutionEntity;
import ar.edu.utn.frc.tup.p4.entities.TestExecutionEntity;
import ar.edu.utn.frc.tup.p4.enums.ExecutionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionType;
import ar.edu.utn.frc.tup.p4.support.EngineFixtures;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExecutionMapperTest {

    private final ExecutionMapper mapper = new ExecutionMapper();

    @Test
    void anAnsweredRunIsADoneSubmissionWithItsAveragedMetrics() {
        Instant now = Instant.now();

        ExecutionEntity execution = mapper.toExecution(null, EngineFixtures.twoPassingCases(), now);

        assertEquals(ExecutionType.SUBMIT, execution.getType());
        assertEquals(ExecutionStatus.DONE, execution.getStatus());
        assertEquals(1024L, execution.getRamUsage());
        assertEquals(50L, execution.getExecutionTime());
        assertEquals(now, execution.getCreationDatetime());
        assertFalse(execution.isCheatingSuspected());
    }

    @Test
    void aRunThatStillWaitsHasNoMetrics() {
        ExecutionEntity execution = mapper.toExecution(null, null, Instant.now());

        assertEquals(ExecutionStatus.WAITING, execution.getStatus());
        assertNull(execution.getRamUsage());
        assertNull(execution.getExecutionTime());
    }

    @Test
    void aRunThatDidNotCompileIsDoneButHasNoMetrics() {
        ExecutionEntity execution = mapper.toExecution(null, RunnerResult.of("error", List.of()), Instant.now());

        assertEquals(ExecutionStatus.DONE, execution.getStatus());
        assertNull(execution.getRamUsage());
        assertNull(execution.getExecutionTime());
    }

    @Test
    void oneTestResultPerCaseWithTheCaseIdAsTheMethod() {
        List<TestExecutionEntity> tests = mapper.toTestExecutions(null, EngineFixtures.twoPassingCases());

        assertEquals(2, tests.size());
        assertEquals("case-1", tests.get(0).getTestMethod());
        assertTrue(tests.get(0).isPassed());
        assertEquals(50f, tests.get(0).getTime());
        assertNull(tests.get(0).getFailureMessage());
        assertNull(tests.get(0).getErrorMessage());
    }

    @Test
    void noTestResultsWhileTheSandboxHasNotAnswered() {
        assertTrue(mapper.toTestExecutions(null, null).isEmpty());
    }

    @Test
    void aFailedCaseSaysItFailedWithoutRevealingTheExpectedOutput() {
        RunnerResult result = RunnerResult.of(null, List.of(EngineFixtures.aCase("case-1", false, false)));

        TestExecutionEntity test = mapper.toTestExecutions(null, result).get(0);

        assertFalse(test.isPassed());
        assertEquals("The output did not match the expected one.", test.getFailureMessage());
        assertNull(test.getErrorMessage());
    }

    @Test
    void aTimedOutCaseIsReportedAsAnError() {
        RunnerResult result = RunnerResult.of(null, List.of(EngineFixtures.aCase("case-1", false, true)));

        TestExecutionEntity test = mapper.toTestExecutions(null, result).get(0);

        assertTrue(test.getErrorMessage().contains("time budget"));
        assertNull(test.getFailureMessage());
    }

    @Test
    void aCaseIdThatFitsIsKeptAsIs() {
        String exactlyFits = "c".repeat(ExecutionMapper.TEST_METHOD_LENGTH);

        assertEquals(exactlyFits, mapper.fitCaseId(exactlyFits));
    }

    @Test
    void aLongCaseIdIsShortenedDeterministicallyAndKeepsItsDetail() {
        String longId = "case-" + "x".repeat(ExecutionMapper.TEST_METHOD_LENGTH * 2);
        RunnerResult result = RunnerResult.of(null, List.of(EngineFixtures.aCase(longId, true, false)));

        TestExecutionEntity test = mapper.toTestExecutions(null, result).get(0);

        assertEquals(ExecutionMapper.TEST_METHOD_LENGTH, test.getTestMethod().length());
        assertEquals(mapper.fitCaseId(longId), test.getTestMethod());
        assertEquals("caseId: " + longId, test.getFailureMessage());
    }

    @Test
    void twoLongIdsWithTheSamePrefixStayApart() {
        String prefix = "y".repeat(ExecutionMapper.TEST_METHOD_LENGTH);

        assertNotEquals(mapper.fitCaseId(prefix + "-one"), mapper.fitCaseId(prefix + "-two"));
    }
}
