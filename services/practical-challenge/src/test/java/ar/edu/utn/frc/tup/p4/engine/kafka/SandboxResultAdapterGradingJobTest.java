package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.engine.runner.CaseFailureKind;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The grading-job answer of Sandbox ({@code score}, {@code suites}, {@code tests}, no {@code result}),
 * read from the JSON the Sandbox repository documents.
 */
class SandboxResultAdapterGradingJobTest {

    private static final String EXECUTION_ID = "550e8400-e29b-41d4-a716-446655440000";

    private final SandboxResultAdapter adapter = new SandboxResultAdapter();

    @Test
    void retainsWeightedScoreEvenWhenOnlyThePassedTestIsReported() {
        SandboxGradingJobPayload body = SandboxContractFixtures.gradingJob("get-execution-completed.json");
        body.setTests(List.of(body.getTests().get(0)));
        body.setSuites(List.of(body.getSuites().get(0)));
        body.setScore(new SandboxGradingJobPayload.ScorePayload(BigDecimal.ONE, BigDecimal.valueOf(4)));

        var result = adapter.toResultGradingJob(EXECUTION_ID, body).getRunnerResult();

        assertEquals(1, result.passedCount());
        assertEquals(0, new BigDecimal("25.00").compareTo(result.getCorrectnessScore()));
        assertFalse(result.isPerformanceApplicable());
    }

    @ParameterizedTest
    @ValueSource(strings = {"-1/100", "101/100", "0/0", "0/-1"})
    void invalidScoresAreEnvironmentErrorsInsteadOfFallingBackToReportedTests(String points) {
        SandboxGradingJobPayload body = SandboxContractFixtures.gradingJob("get-execution-completed.json");
        String[] values = points.split("/");
        body.setScore(new SandboxGradingJobPayload.ScorePayload(new BigDecimal(values[0]), new BigDecimal(values[1])));

        SandboxResult result = adapter.toResultGradingJob(EXECUTION_ID, body);
        assertFalse(result.isGraded());
        assertEquals(CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT, result.getUngradedReason());
    }

    @Test
    void requiresBothScoreComponentsAndRejectsAnotherExecution() {
        SandboxGradingJobPayload body = SandboxContractFixtures.gradingJob("get-execution-completed.json");
        body.setScore(null);
        assertFalse(adapter.toResultGradingJob(EXECUTION_ID, body).isGraded());
        body.setScore(new SandboxGradingJobPayload.ScorePayload(null, BigDecimal.TEN));
        assertFalse(adapter.toResultGradingJob(EXECUTION_ID, body).isGraded());
        body.setScore(new SandboxGradingJobPayload.ScorePayload(BigDecimal.ONE, null));
        assertFalse(adapter.toResultGradingJob(EXECUTION_ID, body).isGraded());
        body.setExecutionId("another-execution");
        assertThrows(InvalidSandboxResultException.class, () -> adapter.toResultGradingJob(EXECUTION_ID, body));
    }

    @Test
    void roundsWeightedCorrectnessWithTheDimensionScale() {
        SandboxGradingJobPayload body = SandboxContractFixtures.gradingJob("get-execution-completed.json");
        body.setScore(new SandboxGradingJobPayload.ScorePayload(BigDecimal.ONE, BigDecimal.valueOf(3)));

        assertEquals(new BigDecimal("33.33"), adapter.toResultGradingJob(EXECUTION_ID, body)
                .getRunnerResult().getCorrectnessScore());
    }

    @Test
    void theDocumentedAnswerIsBoundFromSnakeCaseKeys() {
        SandboxGradingJobPayload body = SandboxContractFixtures.gradingJob("get-execution-completed.json");

        assertEquals(EXECUTION_ID, body.getExecutionId());
        assertEquals("COMPLETED", body.getStatus());
        assertEquals(0, new BigDecimal("87.50").compareTo(body.getScore().getEarned()));
        assertEquals(0, new BigDecimal("100").compareTo(body.getScore().getMax()));
        assertEquals("bordes", body.getSuites().get(1).getId());
        assertEquals("TIMEOUT", body.getSuites().get(1).getStatus());
        assertEquals("ej4.BasicTest", body.getTests().get(0).getClassName());
        assertEquals("sumaPositivos", body.getTests().get(0).getMethodName());
        assertEquals("basicos", body.getTests().get(0).getSuite());
        assertEquals(List.of("fast"), body.getTests().get(1).getTags());
    }

    @Test
    void completedRunMapsEveryTestStatusAndAbortsTheSuiteThatTimedOut() {
        SandboxResult result = adapter.toResultGradingJob(EXECUTION_ID,
                SandboxContractFixtures.gradingJob("get-execution-completed.json"));

        assertTrue(result.isGraded());
        assertEquals(EXECUTION_ID, result.getSandboxExecutionId());
        assertFalse(result.getRunnerResult().hasCompilationError());
        assertEquals(1, result.getRunnerResult().passedCount());
        assertEquals(5, result.getTestsTotal());

        List<CaseResult> cases = result.getRunnerResult().getCases();
        assertEquals("ej4.BasicTest#sumaPositivos", cases.get(0).getCaseId());
        assertTrue(cases.get(0).isPassed());
        assertNull(cases.get(0).getFailureKind());
        assertEquals("sumaNegativos", cases.get(1).getDisplayName());
        assertFalse(cases.get(1).isPassed());
        assertEquals(CaseFailureKind.WRONG_OUTPUT, cases.get(1).getFailureKind());
        assertEquals(CaseFailureKind.EXCEPTION, cases.get(2).getFailureKind());
        assertFalse(cases.get(3).isPassed());
        assertNull(cases.get(3).getFailureKind());
        // The suite that timed out reports no test: it is one aborted case, like a run cut short.
        assertEquals("suite:bordes", cases.get(4).getCaseId());
        assertTrue(cases.get(4).isTimedOut());
        assertEquals(CaseFailureKind.TIMEOUT, cases.get(4).getFailureKind());
    }

    @Test
    void aSuiteInErrorScoresZeroAsOneFailedCase() {
        SandboxGradingJobPayload body = SandboxContractFixtures.gradingJob("get-execution-completed.json");
        body.getSuites().get(1).setStatus("ERROR");

        SandboxResult result = adapter.toResultGradingJob(EXECUTION_ID, body);

        CaseResult suiteCase = result.getRunnerResult().getCases().get(4);
        assertEquals("suite:bordes", suiteCase.getCaseId());
        assertFalse(suiteCase.isPassed());
        assertFalse(suiteCase.isTimedOut());
        assertEquals(CaseFailureKind.EXCEPTION, suiteCase.getFailureKind());
    }

    @Test
    void aSuiteThatRanOutOfMemoryIsAbortedLikeATimeout() {
        SandboxGradingJobPayload body = SandboxContractFixtures.gradingJob("get-execution-completed.json");
        body.getSuites().get(1).setStatus("OOM");

        SandboxResult result = adapter.toResultGradingJob(EXECUTION_ID, body);

        assertTrue(result.getRunnerResult().getCases().get(4).isTimedOut());
    }

    @Test
    void emptyLegacyListsWithoutCompilationEvidenceAreNotBlamedOnTheStudent() {
        SandboxResult result = adapter.toResultGradingJob(EXECUTION_ID,
                SandboxContractFixtures.gradingJob("get-execution-not-compiled.json"));

        assertFalse(result.isGraded());
        assertEquals(CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT, result.getUngradedReason());
    }

    @Test
    void completedWithSuitesThatRanButNoTestIsNotGradedAndBlamedOnTheEnvironment() {
        SandboxGradingJobPayload body = SandboxContractFixtures.gradingJob("get-execution-not-compiled.json");
        body.setSuites(List.of(SandboxGradingJobPayload.SuitePayload.builder()
                .id("basicos")
                .status("COMPLETED")
                .build()));

        SandboxResult result = adapter.toResultGradingJob(EXECUTION_ID, body);

        assertFalse(result.isGraded());
        assertEquals(CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT, result.getUngradedReason());
    }

    @Test
    void carriesTheSuiteOfEveryTestToItsCase() {
        SandboxGradingJobPayload body = SandboxContractFixtures.gradingJob("get-execution-completed.json");
        String suiteOfTheFirstTest = body.getTests().get(0).getSuite();

        assertTrue(suiteOfTheFirstTest != null && !suiteOfTheFirstTest.isBlank(),
                "the fixture declares the suite of every test");
        assertEquals(suiteOfTheFirstTest,
                adapter.toResultGradingJob(EXECUTION_ID, body).getRunnerResult().getCases().get(0).getSuite());
    }

    @Test
    void aRunCutShortByTimeIsGradedAsOneAbortedCase() {
        SandboxResult result = adapter.toResultGradingJob(EXECUTION_ID,
                SandboxContractFixtures.gradingJob("get-execution-timeout.json"));

        assertTrue(result.isGraded());
        assertEquals(1, result.getRunnerResult().getCases().size());
        assertTrue(result.getRunnerResult().getCases().get(0).isTimedOut());
        assertTrue(result.getRunnerResult().getCases().get(0).isTimeUnknown());
        assertNull(result.getRunnerResult().getMetrics().getAvgExecutionTimeMs());
        assertEquals(CaseFailureKind.TIMEOUT, result.getRunnerResult().getCases().get(0).getFailureKind());
    }

    @Test
    void aRunCutShortByMemoryIsGradedAsOneAbortedCase() {
        SandboxResult result = adapter.toResultGradingJob(EXECUTION_ID,
                SandboxContractFixtures.gradingJob("get-execution-memory-limit.json"));

        assertTrue(result.isGraded());
        assertTrue(result.getRunnerResult().getCases().get(0).isTimedOut());
        assertFalse(result.getRunnerResult().isPerformanceApplicable());
        assertNull(result.getRunnerResult().getMetrics().getAvgExecutionTimeMs());
    }

    @Test
    void anInternalErrorIsNeverGradedAsZero() {
        SandboxResult result = adapter.toResultGradingJob(EXECUTION_ID,
                SandboxContractFixtures.gradingJob("get-execution-internal-error.json"));

        assertFalse(result.isGraded());
        assertEquals(CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT, result.getUngradedReason());
    }

    @Test
    void aRunThatIsNotTerminalYetIsReportedAsUnavailableSoItIsRetried() {
        SandboxGradingJobPayload running = SandboxContractFixtures.gradingJob("get-execution-running.json");

        assertThrows(SandboxResultUnavailableException.class, () -> adapter.toResultGradingJob(EXECUTION_ID, running));
    }

    @Test
    void aBodyThatCannotBeUnderstoodIsRejectedFailClosed() {
        assertThrows(InvalidSandboxResultException.class, () -> adapter.toResultGradingJob(EXECUTION_ID, null));
        assertThrows(InvalidSandboxResultException.class,
                () -> adapter.toResultGradingJob(EXECUTION_ID, new SandboxGradingJobPayload()));
        SandboxGradingJobPayload unknown = new SandboxGradingJobPayload();
        unknown.setStatus("EXPLODED");
        assertThrows(InvalidSandboxResultException.class, () -> adapter.toResultGradingJob(EXECUTION_ID, unknown));
    }

    @Test
    void aNullElementInTheListsIsRejectedFailClosed() {
        SandboxGradingJobPayload nullTest = SandboxContractFixtures.gradingJob("get-execution-completed.json");
        nullTest.setTests(Arrays.asList(nullTest.getTests().get(0), null));
        SandboxGradingJobPayload nullSuite = SandboxContractFixtures.gradingJob("get-execution-completed.json");
        nullSuite.setSuites(Arrays.asList(nullSuite.getSuites().get(0), null));

        assertThrows(InvalidSandboxResultException.class, () -> adapter.toResultGradingJob(EXECUTION_ID, nullTest));
        assertThrows(InvalidSandboxResultException.class, () -> adapter.toResultGradingJob(EXECUTION_ID, nullSuite));
    }

    @Test
    void aTestWithAnUnknownStatusIsNotPassedAndCarriesNoFailureKind() {
        SandboxGradingJobPayload body = SandboxContractFixtures.gradingJob("get-execution-completed.json");
        body.getTests().get(0).setStatus("NOT_RUN");

        SandboxResult result = adapter.toResultGradingJob(EXECUTION_ID, body);

        assertFalse(result.getRunnerResult().getCases().get(0).isPassed());
        assertNull(result.getRunnerResult().getCases().get(0).getFailureKind());
    }

    @ParameterizedTest
    @ValueSource(strings = {"FUTURE", ""})
    void anUnknownSuiteStatusCannotProduceACompletedGrade(String status) {
        SandboxGradingJobPayload body = SandboxContractFixtures.gradingJob("get-execution-completed.json");
        body.getSuites().get(0).setStatus(status);

        assertThrows(InvalidSandboxResultException.class, () -> adapter.toResultGradingJob(EXECUTION_ID, body));
    }

    @Test
    void aTestWithoutClassNameUsesTheMethodNameAsCaseId() {
        SandboxGradingJobPayload body = SandboxContractFixtures.gradingJob("get-execution-completed.json");
        body.getTests().get(0).setClassName(null);

        SandboxResult result = adapter.toResultGradingJob(EXECUTION_ID, body);

        assertEquals("sumaPositivos", result.getRunnerResult().getCases().get(0).getCaseId());
    }

    @Test
    void explicitSuccessfulCompilationKeepsEveryExistingCaseAndScoreInput() {
        SandboxGradingJobPayload body = SandboxContractFixtures.gradingJob("get-execution-completed.json");
        SandboxResult legacy = adapter.toResultGradingJob(EXECUTION_ID, body);
        body.setCompilation(new SandboxGradingJobPayload.CompilationPayload("OK"));

        SandboxResult explicit = adapter.toResultGradingJob(EXECUTION_ID, body);

        assertEquals(legacy.getRunnerResult(), explicit.getRunnerResult());
        assertEquals(legacy.getTestsTotal(), explicit.getTestsTotal());
        assertEquals(legacy.isGraded(), explicit.isGraded());
    }

    @ParameterizedTest
    @ValueSource(strings = {"OK", "FAILED", "FUTURE"})
    void compilationEvidenceDoesNotBypassNullElementValidation(String status) {
        SandboxGradingJobPayload body = SandboxContractFixtures.gradingJob("get-execution-not-compiled.json");
        body.setCompilation(new SandboxGradingJobPayload.CompilationPayload(status));
        body.setTests(Arrays.asList((SandboxGradingJobPayload.TestPayload) null));

        assertThrows(InvalidSandboxResultException.class, () -> adapter.toResultGradingJob(EXECUTION_ID, body));
        body.setTests(List.of());
        body.setSuites(Arrays.asList((SandboxGradingJobPayload.SuitePayload) null));
        assertThrows(InvalidSandboxResultException.class, () -> adapter.toResultGradingJob(EXECUTION_ID, body));
    }

    @ParameterizedTest
    @ValueSource(strings = {"QUEUED", "RUNNING", "TIMEOUT", "MEMORY_LIMIT", "INTERNAL_ERROR"})
    void compilationEvidenceDoesNotChangeOtherExecutionStatuses(String status) {
        SandboxGradingJobPayload body = SandboxContractFixtures.gradingJob("get-execution-not-compiled.json");
        body.setStatus(status);
        body.setCompilation(new SandboxGradingJobPayload.CompilationPayload("FAILED"));

        if ("QUEUED".equals(status) || "RUNNING".equals(status)) {
            assertThrows(SandboxResultUnavailableException.class, () -> adapter.toResultGradingJob(EXECUTION_ID, body));
        } else if ("INTERNAL_ERROR".equals(status)) {
            assertFalse(adapter.toResultGradingJob(EXECUTION_ID, body).isGraded());
        } else {
            SandboxResult result = adapter.toResultGradingJob(EXECUTION_ID, body);
            assertFalse(result.getRunnerResult().hasCompilationError());
            assertTrue(result.getRunnerResult().getCases().get(0).isTimedOut());
        }
    }
}
