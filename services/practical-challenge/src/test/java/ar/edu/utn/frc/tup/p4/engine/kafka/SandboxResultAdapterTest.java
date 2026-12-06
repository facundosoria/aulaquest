package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackGenerator;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackInput;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseFailureKind;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;
import ar.edu.utn.frc.tup.p4.support.SandboxFixtures;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SandboxResultAdapterTest {

    private static final String EXECUTION_ID = "0b9f4c1e-5a51-4c1f-9b53-3f1b7d2c9a10";

    private final SandboxResultAdapter adapter = new SandboxResultAdapter();

    @Test
    void aNoticeCarriesTheExecutionIdAndTheStatus() {
        SandboxExecutionNotice notice = adapter.toNotice(SandboxExecutionCompletedPayload.builder()
                .executionId("  " + EXECUTION_ID.toUpperCase() + " ").status(" TIMEOUT ")
                .attemptId("bug-fix-baseline:abc").build());

        assertEquals(EXECUTION_ID, notice.getExecutionId());
        assertEquals(SandboxExecutionStatus.TIMEOUT, notice.getStatus());
        assertEquals("bug-fix-baseline:abc", notice.getAttemptId());
    }

    @Test
    void everyTerminalStatusIsUnderstood() {
        for (SandboxExecutionStatus status : SandboxExecutionStatus.values()) {
            assertEquals(status, adapter.toNotice(SandboxExecutionCompletedPayload.builder()
                    .executionId(EXECUTION_ID).status(status.name()).build()).getStatus());
        }
    }

    @Test
    void rejectsANoticeItCannotUnderstand() {
        assertThrows(InvalidSandboxResultException.class, () -> adapter.toNotice(null));
        assertThrows(InvalidSandboxResultException.class, () -> adapter.toNotice(notice(null, "COMPLETED")));
        assertThrows(InvalidSandboxResultException.class, () -> adapter.toNotice(notice("  ", "COMPLETED")));
        assertThrows(InvalidSandboxResultException.class, () -> adapter.toNotice(notice("attempt-1", "COMPLETED")));
        assertThrows(InvalidSandboxResultException.class, () -> adapter.toNotice(notice(EXECUTION_ID, null)));
        assertThrows(InvalidSandboxResultException.class, () -> adapter.toNotice(notice(EXECUTION_ID, " ")));
        assertThrows(InvalidSandboxResultException.class, () -> adapter.toNotice(notice(EXECUTION_ID, "RUNNING")));
    }

    @Test
    void aSuiteThatRanIsMappedCaseByCaseWithTimesInMilliseconds() {
        SandboxResult result = adapter.toResult(EXECUTION_ID, finished(0, "", report("TEST-MainTest.xml",
                "<testsuite><testcase classname=\"app.MainTest\" name=\"adds\" time=\"0.125\"/>"
                        + "<testcase classname=\"app.MainTest\" name=\"subtracts\" time=\"0.375\"/></testsuite>")));

        assertTrue(result.isGraded());
        assertEquals(EXECUTION_ID, result.getSandboxExecutionId());
        assertEquals(2, result.getTestsTotal());
        assertFalse(result.getRunnerResult().hasCompilationError());
        assertEquals(2, result.getRunnerResult().passedCount());
        CaseResult first = result.getRunnerResult().getCases().get(0);
        assertEquals("app.MainTest#adds", first.getCaseId());
        assertEquals(125, first.getExecutionTimeMs());
        assertEquals(0, BigDecimal.valueOf(250).compareTo(result.getRunnerResult().getMetrics().getAvgExecutionTimeMs()));
    }

    @Test
    void aFailureOrAnErrorMakesTheCaseFail() {
        SandboxResult result = adapter.toResult(EXECUTION_ID, finished(0, "", report("TEST-MainTest.xml",
                "<testsuite><testcase classname=\"MainTest\" name=\"ok\" time=\"0.01\"/>"
                        + "<testcase classname=\"MainTest\" name=\"failed\" time=\"0.01\"><failure message=\"x\"/></testcase>"
                        + "<testcase classname=\"MainTest\" name=\"errored\" time=\"0.01\"><error message=\"y\"/></testcase>"
                        + "</testsuite>")));

        assertEquals(3, result.getTestsTotal());
        assertEquals(1, result.getRunnerResult().passedCount());
    }

    @Test
    void aSkippedTestDoesNotCount() {
        SandboxResult result = adapter.toResult(EXECUTION_ID, finished(0, "", report("TEST-MainTest.xml",
                "<testsuite><testcase classname=\"MainTest\" name=\"ok\" time=\"0.01\"/>"
                        + "<testcase classname=\"MainTest\" name=\"later\" time=\"0\"><skipped/></testcase></testsuite>")));

        assertEquals(1, result.getTestsTotal());
        assertEquals(1, result.getRunnerResult().passedCount());
    }

    @Test
    void onlyTheJunitReportsAreRead() {
        SandboxResult result = adapter.toResult(EXECUTION_ID, finished(0, "",
                report("TEST-MainTest.xml", "<testsuite><testcase classname=\"A\" name=\"a\" time=\"0\"/></testsuite>"),
                report("build.log", "not xml at all"),
                report("other.xml", "<testsuite><testcase classname=\"B\" name=\"b\" time=\"0\"/></testsuite>")));

        assertEquals(1, result.getTestsTotal());
        assertEquals("A#a", result.getRunnerResult().getCases().get(0).getCaseId());
    }

    @Test
    void aSolutionThatDoesNotCompileIsNoCompileWithTheStderr() {
        SandboxResult result = adapter.toResult(EXECUTION_ID, finished(40, "Main.java:3: error"));

        assertTrue(result.isGraded());
        assertTrue(result.getRunnerResult().hasCompilationError());
        assertEquals("Main.java:3: error", result.getRunnerResult().getCompilationError());
        assertEquals(0, result.getTestsTotal());
        assertTrue(result.getRunnerResult().getCases().isEmpty());
    }

    @Test
    void aSolutionThatDoesNotCompileAndSaysNothingStillHasAnError() {
        SandboxResult result = adapter.toResult(EXECUTION_ID, finished(40, "  "));

        assertTrue(result.getRunnerResult().hasCompilationError());
    }

    @Test
    void aNonZeroExitCodeOtherThanFortyIsAlsoTreatedAsANonCompilingSolutionWhenThereAreNoCases() {
        SandboxResult result = adapter.toResult(EXECUTION_ID, finished(41, "Suite.java:9: error"));

        assertTrue(result.isGraded());
        assertTrue(result.getRunnerResult().hasCompilationError());
        assertEquals("Suite.java:9: error", result.getRunnerResult().getCompilationError());
        assertEquals(0, result.getTestsTotal());
    }

    @Test
    void aFailingTestCaseWithANonZeroExitCodeIsStillGradedNormally() {
        SandboxResult result = adapter.toResult(EXECUTION_ID, finished(1, "", report("TEST-MainTest.xml",
                "<testsuite><testcase classname=\"MainTest\" name=\"ok\" time=\"0.01\"/>"
                        + "<testcase classname=\"MainTest\" name=\"failed\" time=\"0.01\"><failure message=\"x\"/></testcase>"
                        + "</testsuite>")));

        assertTrue(result.isGraded());
        assertFalse(result.getRunnerResult().hasCompilationError());
        assertEquals(2, result.getTestsTotal());
        assertEquals(1, result.getRunnerResult().passedCount());
    }

    @Test
    void anEmptySuiteIsAnEnvironmentProblemNotTheStudents() {
        SandboxResult result = adapter.toResult(EXECUTION_ID, finished(0, "",
                report("TEST-MainTest.xml", "<testsuite tests=\"0\"/>")));

        assertFalse(result.isGraded());
        assertEquals(CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT, result.getUngradedReason());
        assertFalse(result.getUngradedFeedback().contains("System.exit"));
        assertTrue(result.getUngradedFeedback().contains("No es tu culpa"));
    }

    @Test
    void aRunWithNoJunitReportAtAllIsAnEnvironmentProblemToo() {
        SandboxResult renamed = adapter.toResult(EXECUTION_ID, finished(0, "",
                report("results.xml", "<testsuite><testcase classname=\"A\" name=\"a\" time=\"0\"/></testsuite>")));
        SandboxResult noReports = adapter.toResult(EXECUTION_ID, finished(0, ""));

        assertEquals(CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT, renamed.getUngradedReason());
        assertEquals(CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT, noReports.getUngradedReason());
    }

    @Test
    void aSuiteWhereEveryTestIsSkippedIsAnEnvironmentProblem() {
        SandboxResult result = adapter.toResult(EXECUTION_ID, finished(0, "", report("TEST-MainTest.xml",
                "<testsuite><testcase classname=\"A\" name=\"a\" time=\"0\"><skipped/></testcase></testsuite>")));

        assertEquals(CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT, result.getUngradedReason());
    }

    @Test
    void aMissingOrBrokenTimeIsUnknownNeverZero() {
        SandboxResult result = adapter.toResult(EXECUTION_ID, finished(0, "", report("TEST-MainTest.xml",
                "<testsuite><testcase classname=\"A\" name=\"noTime\"/>"
                        + "<testcase classname=\"A\" name=\"garbage\" time=\"soon\"/>"
                        + "<testcase classname=\"A\" name=\"negative\" time=\"-1\"/>"
                        + "<testcase classname=\"A\" name=\"known\" time=\"0.5\"/></testsuite>")));

        List<CaseResult> cases = result.getRunnerResult().getCases();
        assertTrue(cases.get(0).isTimeUnknown());
        assertTrue(cases.get(1).isTimeUnknown());
        assertTrue(cases.get(2).isTimeUnknown());
        assertFalse(cases.get(3).isTimeUnknown());
        assertEquals(500, cases.get(3).getExecutionTimeMs());
        assertEquals(0, BigDecimal.valueOf(500).compareTo(result.getRunnerResult().getMetrics().getAvgExecutionTimeMs()));
    }

    @Test
    void memoryIsNotMeasuredSoItIsNotReportedAsZero() {
        SandboxResult result = adapter.toResult(EXECUTION_ID, finished(0, "", report("TEST-MainTest.xml",
                "<testsuite><testcase classname=\"A\" name=\"a\" time=\"0.1\"/></testsuite>")));

        assertNull(result.getRunnerResult().getCases().get(0).getRamKb());
        assertNull(result.getRunnerResult().getMetrics().getAvgRamKb());
    }

    @Test
    void aReportLargerThanTheLimitIsRejectedBeforeItIsParsed() {
        String huge = "A".repeat(JunitReportParser.MAX_REPORT_CHARS + 1);

        assertThrows(InvalidSandboxResultException.class, () -> adapter.toResult(EXECUTION_ID, finished(0, "",
                new SandboxExecutionResultPayload.ReportPayload("TEST-MainTest.xml", huge))));
    }

    @Test
    void aReportWithTooManyCasesIsRejected() {
        StringBuilder xml = new StringBuilder("<testsuite>");
        for (int index = 0; index <= JunitReportParser.MAX_CASES; index++) {
            xml.append("<testcase classname=\"A\" name=\"t").append(index).append("\" time=\"0\"/>");
        }

        assertThrows(InvalidSandboxResultException.class, () -> adapter.toResult(EXECUTION_ID, finished(0, "",
                report("TEST-MainTest.xml", xml.append("</testsuite>").toString()))));
    }

    @Test
    void anyOtherNonZeroExitCodeWithNoCasesIsAlsoTreatedAsANonCompilingSolution() {
        SandboxResult result = adapter.toResult(EXECUTION_ID, finished(99, ""));

        assertTrue(result.isGraded());
        assertTrue(result.getRunnerResult().hasCompilationError());
        assertEquals(0, result.getTestsTotal());
    }

    @Test
    void aRunCutShortHasOneAbortedCaseAndNoPassedTest() {
        SandboxResult result = adapter.cutShort(EXECUTION_ID);

        assertTrue(result.isGraded());
        assertEquals(EXECUTION_ID, result.getSandboxExecutionId());
        assertEquals(0, result.getTestsTotal());
        assertFalse(result.getRunnerResult().hasCompilationError());
        assertEquals(0, result.getRunnerResult().passedCount());
        assertTrue(result.getRunnerResult().getCases().get(0).isTimedOut());
        assertEquals(CaseFailureKind.TIMEOUT, result.getRunnerResult().getCases().get(0).getFailureKind());
    }

    @Test
    void aRunCutShortGetsTheSameTimeoutFeedbackAsALocalTimeout() {
        FeedbackGenerator generator = new FeedbackGenerator();
        RunnerResult sandbox = adapter.cutShort(EXECUTION_ID).getRunnerResult();
        RunnerResult local = RunnerResult.of(null, List.of(CaseResult.builder().caseId("execution").passed(false)
                .timedOut(true).failureKind(CaseFailureKind.TIMEOUT).build()));

        List<String> sandboxFeedback = generator.generate(completed(sandbox));

        assertEquals(generator.generate(completed(local)), sandboxFeedback);
        assertEquals(1, sandboxFeedback.size());
        assertTrue(sandboxFeedback.get(0).startsWith("Se pasó del tiempo límite al correr «execution»"));
    }

    private FeedbackInput completed(RunnerResult run) {
        return FeedbackInput.builder().status(EngineResultStatus.COMPLETED).runnerResult(run)
                .testsPassed((int) run.passedCount()).testsTotal(run.totalCount()).build();
    }

    @Test
    void rejectsABodyItCannotUnderstand() {
        assertThrows(InvalidSandboxResultException.class, () -> adapter.toResult(EXECUTION_ID, null));
        assertThrows(InvalidSandboxResultException.class,
                () -> adapter.toResult(EXECUTION_ID, SandboxExecutionResultPayload.builder().build()));
        assertThrows(InvalidSandboxResultException.class, () -> adapter.toResult(EXECUTION_ID,
                SandboxExecutionResultPayload.builder()
                        .result(new SandboxExecutionResultPayload.ResultPayload()).build()));
        assertThrows(InvalidSandboxResultException.class, () -> adapter.toResult(EXECUTION_ID,
                finished(0, "", report("TEST-MainTest.xml", "<testsuite><unclosed>"))));
        assertThrows(InvalidSandboxResultException.class, () -> adapter.toResult(EXECUTION_ID, finished(0, "",
                new SandboxExecutionResultPayload.ReportPayload("TEST-MainTest.xml", "%%% not base64 %%%"))));
        assertThrows(InvalidSandboxResultException.class, () -> adapter.toResult(EXECUTION_ID, finished(0, "",
                new SandboxExecutionResultPayload.ReportPayload("TEST-MainTest.xml", null))));
    }

    @Test
    void aReportWithADoctypeIsRejected() {
        String hostile = "<!DOCTYPE testsuite [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]><testsuite>&xxe;</testsuite>";

        assertThrows(InvalidSandboxResultException.class,
                () -> adapter.toResult(EXECUTION_ID, finished(0, "", report("TEST-MainTest.xml", hostile))));
    }

    private SandboxExecutionResultPayload finished(int exitCode, String stderr,
            SandboxExecutionResultPayload.ReportPayload... reports) {
        return SandboxFixtures.finished(exitCode, stderr, List.of(reports));
    }

    private SandboxExecutionResultPayload.ReportPayload report(String name, String xml) {
        return SandboxFixtures.report(name, xml);
    }

    private SandboxExecutionCompletedPayload notice(String executionId, String status) {
        return SandboxExecutionCompletedPayload.builder().executionId(executionId).status(status).build();
    }
}
