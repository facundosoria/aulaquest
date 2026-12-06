package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.engine.runner.CaseFailureKind;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SandboxResultAdapterV2Test {

    private static final String EXECUTION_ID = "0b9f4c1e-5a51-4c1f-9b53-3f1b7d2c9a10";

    private final SandboxResultAdapter adapter = new SandboxResultAdapter();

    @Test
    void completedWithMixOfPassedFailedErrorSkippedMapsCasesCorrectly() {
        SandboxNormalizedResultPayload body = SandboxNormalizedResultPayload.builder()
                .schemaVersion(1)
                .status("COMPLETED")
                .compiled(true)
                .tests(List.of(
                        test("app.MainTest", "testAdd", "PASSED"),
                        test("app.MainTest", "testSubtract", "FAILED"),
                        test("app.MainTest", "testDivide", "ERROR"),
                        test("app.MainTest", "testSkipped", "SKIPPED")))
                .build();

        SandboxResult result = adapter.toResultV2(EXECUTION_ID, body);

        assertTrue(result.isGraded());
        assertEquals(EXECUTION_ID, result.getSandboxExecutionId());
        assertEquals(4, result.getTestsTotal());
        assertFalse(result.getRunnerResult().hasCompilationError());
        assertEquals(1, result.getRunnerResult().passedCount());

        List<CaseResult> cases = result.getRunnerResult().getCases();
        assertEquals("app.MainTest#testAdd", cases.get(0).getCaseId());
        assertTrue(cases.get(0).isPassed());
        assertNull(cases.get(0).getFailureKind());

        assertEquals("app.MainTest#testSubtract", cases.get(1).getCaseId());
        assertFalse(cases.get(1).isPassed());
        assertEquals(CaseFailureKind.WRONG_OUTPUT, cases.get(1).getFailureKind());

        assertEquals("app.MainTest#testDivide", cases.get(2).getCaseId());
        assertFalse(cases.get(2).isPassed());
        assertEquals(CaseFailureKind.EXCEPTION, cases.get(2).getFailureKind());

        assertEquals("app.MainTest#testSkipped", cases.get(3).getCaseId());
        assertFalse(cases.get(3).isPassed());
        assertNull(cases.get(3).getFailureKind());
    }

    @Test
    void completedWithoutCompilationReturnsCompilationError() {
        SandboxNormalizedResultPayload body = SandboxNormalizedResultPayload.builder()
                .schemaVersion(1)
                .status("COMPLETED")
                .compiled(false)
                .tests(List.of())
                .build();

        SandboxResult result = adapter.toResultV2(EXECUTION_ID, body);

        assertTrue(result.isGraded());
        assertTrue(result.getRunnerResult().hasCompilationError());
        assertEquals(0, result.getTestsTotal());
        assertTrue(result.getRunnerResult().getCases().isEmpty());
    }

    @Test
    void timeoutReturnsAbortedCase() {
        SandboxNormalizedResultPayload body = SandboxNormalizedResultPayload.builder()
                .schemaVersion(1)
                .status("TIMEOUT")
                .build();

        SandboxResult result = adapter.toResultV2(EXECUTION_ID, body);

        assertTrue(result.isGraded());
        assertEquals(EXECUTION_ID, result.getSandboxExecutionId());
        assertEquals(0, result.getTestsTotal());
        assertFalse(result.getRunnerResult().hasCompilationError());
        assertEquals(1, result.getRunnerResult().getCases().size());
        assertTrue(result.getRunnerResult().getCases().get(0).isTimedOut());
        assertEquals(CaseFailureKind.TIMEOUT, result.getRunnerResult().getCases().get(0).getFailureKind());
    }

    @Test
    void oomReturnsAbortedCase() {
        SandboxNormalizedResultPayload body = SandboxNormalizedResultPayload.builder()
                .schemaVersion(1)
                .status("OOM")
                .build();

        SandboxResult result = adapter.toResultV2(EXECUTION_ID, body);

        assertTrue(result.isGraded());
        assertEquals(1, result.getRunnerResult().getCases().size());
        assertTrue(result.getRunnerResult().getCases().get(0).isTimedOut());
    }

    @Test
    void memoryLimitAliasIsNormalizedToOom() {
        SandboxNormalizedResultPayload body = SandboxNormalizedResultPayload.builder()
                .schemaVersion(1)
                .status("MEMORY_LIMIT")
                .build();

        SandboxResult result = adapter.toResultV2(EXECUTION_ID, body);

        assertTrue(result.isGraded());
        assertEquals(1, result.getRunnerResult().getCases().size());
    }

    @Test
    void infraErrorReturnsUngraded() {
        SandboxNormalizedResultPayload body = SandboxNormalizedResultPayload.builder()
                .schemaVersion(1)
                .status("INFRA_ERROR")
                .build();

        SandboxResult result = adapter.toResultV2(EXECUTION_ID, body);

        assertFalse(result.isGraded());
        assertEquals(CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT, result.getUngradedReason());
        assertTrue(result.getUngradedFeedback().contains("Error del entorno"));
    }

    @Test
    void internalErrorAliasIsNormalizedToInfraError() {
        SandboxNormalizedResultPayload body = SandboxNormalizedResultPayload.builder()
                .schemaVersion(1)
                .status("INTERNAL_ERROR")
                .build();

        SandboxResult result = adapter.toResultV2(EXECUTION_ID, body);

        assertFalse(result.isGraded());
        assertEquals(CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT, result.getUngradedReason());
    }

    @Test
    void unknownStatusReturnsUngraded() {
        SandboxNormalizedResultPayload body = SandboxNormalizedResultPayload.builder()
                .schemaVersion(1)
                .status("UNKNOWN_STATUS")
                .build();

        SandboxResult result = adapter.toResultV2(EXECUTION_ID, body);

        assertFalse(result.isGraded());
        assertEquals(CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT, result.getUngradedReason());
    }

    @Test
    void completedWithoutClassNameUsesMethodNameForCaseId() {
        SandboxNormalizedResultPayload body = SandboxNormalizedResultPayload.builder()
                .schemaVersion(1)
                .status("COMPLETED")
                .compiled(true)
                .tests(List.of(test(null, "testSomething", "PASSED")))
                .build();

        SandboxResult result = adapter.toResultV2(EXECUTION_ID, body);

        assertEquals("testSomething", result.getRunnerResult().getCases().get(0).getCaseId());
    }

    @Test
    void displayNameIsAlwaysTheMethodName() {
        SandboxNormalizedResultPayload body = SandboxNormalizedResultPayload.builder()
                .schemaVersion(1)
                .status("COMPLETED")
                .compiled(true)
                .tests(List.of(test("app.Test", "myTestCase", "PASSED")))
                .build();

        SandboxResult result = adapter.toResultV2(EXECUTION_ID, body);

        CaseResult caseResult = result.getRunnerResult().getCases().get(0);
        assertEquals("myTestCase", caseResult.getDisplayName());
    }

    @Test
    void reportsAreNotParsedInV2() {
        SandboxNormalizedResultPayload body = SandboxNormalizedResultPayload.builder()
                .schemaVersion(1)
                .status("COMPLETED")
                .compiled(true)
                .tests(List.of(test("app.Test", "test1", "PASSED")))
                .reports(List.of(
                        report("TEST-MainTest.xml", "PEFJQSBiYXNlNjQgY29udGVudD4=")))
                .build();

        SandboxResult result = adapter.toResultV2(EXECUTION_ID, body);

        assertTrue(result.isGraded());
        assertEquals(1, result.getTestsTotal());
    }

    @Test
    void nullBodyThrowsException() {
        assertThrows(InvalidSandboxResultException.class, () -> adapter.toResultV2(EXECUTION_ID, null));
    }

    @Test
    void unsupportedSchemaVersionThrowsException() {
        SandboxNormalizedResultPayload body = SandboxNormalizedResultPayload.builder()
                .schemaVersion(2)
                .status("COMPLETED")
                .build();

        assertThrows(InvalidSandboxResultException.class, () -> adapter.toResultV2(EXECUTION_ID, body));
    }

    @Test
    void nullStatusThrowsException() {
        SandboxNormalizedResultPayload body = SandboxNormalizedResultPayload.builder()
                .schemaVersion(1)
                .status(null)
                .build();

        assertThrows(InvalidSandboxResultException.class, () -> adapter.toResultV2(EXECUTION_ID, body));
    }

    @Test
    void blankStatusThrowsException() {
        SandboxNormalizedResultPayload body = SandboxNormalizedResultPayload.builder()
                .schemaVersion(1)
                .status("   ")
                .build();

        assertThrows(InvalidSandboxResultException.class, () -> adapter.toResultV2(EXECUTION_ID, body));
    }

    @Test
    void unknownTestStateIsLoggedAndTreatedAsNotPassed() {
        SandboxNormalizedResultPayload body = SandboxNormalizedResultPayload.builder()
                .schemaVersion(1)
                .status("COMPLETED")
                .compiled(true)
                .tests(List.of(test("app.Test", "test1", "UNKNOWN_STATE")))
                .build();

        SandboxResult result = adapter.toResultV2(EXECUTION_ID, body);

        assertTrue(result.isGraded());
        CaseResult caseResult = result.getRunnerResult().getCases().get(0);
        assertFalse(caseResult.isPassed());
        assertNull(caseResult.getFailureKind());
    }

    @Test
    void noMessageOrTraceIsExposedToStudent() {
        SandboxNormalizedResultPayload body = SandboxNormalizedResultPayload.builder()
                .schemaVersion(1)
                .status("COMPLETED")
                .compiled(true)
                .tests(List.of(test("app.Test", "test1", "FAILED")))
                .build();

        SandboxResult result = adapter.toResultV2(EXECUTION_ID, body);

        CaseResult caseResult = result.getRunnerResult().getCases().get(0);
        assertNull(caseResult.getExceptionType());
        assertNull(caseResult.getErrorFile());
        assertNull(caseResult.getErrorMethod());
        assertNull(caseResult.getErrorLine());
    }

    @Test
    void compiledFlagIsFalseWhenSuitesHaveErrorStatus() {
        SandboxNormalizedResultPayload body = SandboxNormalizedResultPayload.builder()
                .schemaVersion(1)
                .status("COMPLETED")
                .compiled(null)
                .suites(List.of(
                        suite("suite1", "COMPILATION_ERROR")))
                .tests(List.of())
                .build();

        SandboxResult result = adapter.toResultV2(EXECUTION_ID, body);

        assertTrue(result.isGraded());
        assertTrue(result.getRunnerResult().hasCompilationError());
    }

    @Test
    void casePessimisticMissingTestState() {
        SandboxNormalizedResultPayload body = SandboxNormalizedResultPayload.builder()
                .schemaVersion(1)
                .status("COMPLETED")
                .compiled(true)
                .tests(List.of(test("app.Test", "test1", null)))
                .build();

        SandboxResult result = adapter.toResultV2(EXECUTION_ID, body);

        assertTrue(result.isGraded());
        CaseResult caseResult = result.getRunnerResult().getCases().get(0);
        assertFalse(caseResult.isPassed());
        assertNull(caseResult.getFailureKind());
    }

    @Test
    void casePessimisticZeroSchemaVersion() {
        SandboxNormalizedResultPayload body = SandboxNormalizedResultPayload.builder()
                .schemaVersion(0)
                .status("COMPLETED")
                .build();

        assertThrows(InvalidSandboxResultException.class, () -> adapter.toResultV2(EXECUTION_ID, body));
    }

    @Test
    void casePessimisticNegativeSchemaVersion() {
        SandboxNormalizedResultPayload body = SandboxNormalizedResultPayload.builder()
                .schemaVersion(-1)
                .status("COMPLETED")
                .build();

        assertThrows(InvalidSandboxResultException.class, () -> adapter.toResultV2(EXECUTION_ID, body));
    }

    @Test
    void completedWithTests_TimeUnknownIsTrue() {
        SandboxNormalizedResultPayload body = SandboxNormalizedResultPayload.builder()
                .schemaVersion(1)
                .status("COMPLETED")
                .compiled(true)
                .tests(List.of(test("app.Test", "testCase", "PASSED")))
                .build();

        SandboxResult result = adapter.toResultV2(EXECUTION_ID, body);

        assertTrue(result.isGraded());
        CaseResult caseResult = result.getRunnerResult().getCases().get(0);
        assertTrue(caseResult.isTimeUnknown());
        assertNull(caseResult.getRamKb());
    }

    @Test
    void completedWithoutTests_IsUngraded() {
        SandboxNormalizedResultPayload body = SandboxNormalizedResultPayload.builder()
                .schemaVersion(1)
                .status("COMPLETED")
                .compiled(true)
                .tests(List.of())
                .build();

        SandboxResult result = adapter.toResultV2(EXECUTION_ID, body);

        assertFalse(result.isGraded());
        assertEquals(CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT, result.getUngradedReason());
        assertTrue(result.getUngradedFeedback().contains("Error del entorno"));
    }

    @Test
    void malformedSuitesWithNull_FailsClosed() {
        java.util.List<SandboxNormalizedResultPayload.SuitePayload> suites = new java.util.ArrayList<>();
        suites.add(null);
        SandboxNormalizedResultPayload body = SandboxNormalizedResultPayload.builder()
                .schemaVersion(1)
                .status("COMPLETED")
                .compiled(null)
                .tests(List.of())
                .suites(suites)
                .build();

        assertThrows(InvalidSandboxResultException.class, () -> adapter.toResultV2(EXECUTION_ID, body));
    }

    private SandboxNormalizedResultPayload.TestPayload test(String className, String methodName, String state) {
        return SandboxNormalizedResultPayload.TestPayload.builder()
                .className(className)
                .methodName(methodName)
                .state(state)
                .build();
    }

    private SandboxNormalizedResultPayload.ReportPayload report(String name, String content) {
        return SandboxNormalizedResultPayload.ReportPayload.builder()
                .name(name)
                .content(content)
                .build();
    }

    private SandboxNormalizedResultPayload.SuitePayload suite(String id, String status) {
        return SandboxNormalizedResultPayload.SuitePayload.builder()
                .id(id)
                .status(status)
                .build();
    }
}
