package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;
import ar.edu.utn.frc.tup.p4.services.ExecutionMapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Contract projections of the real G08 Vitest reports; normalization belongs to Sandbox. */
class SandboxResultAdapterVitestTest {

    private final SandboxResultAdapter adapter = new SandboxResultAdapter();

    @Test
    void preservesFileNamesNestedNamesAndSkippedTestsThroughPersistence() {
        var result = adapter.toResultGradingJob("vitest", fixture("mixed"));
        assertTrue(result.isGraded());
        var run = result.getRunnerResult();
        assertEquals(7, run.getCases().size());
        assertEquals(5, run.passedCount());
        assertEquals("generated.test.js#math > nested > divides", run.getCases().get(2).getCaseId());
        assertTrue(run.getCases().get(3).isIgnored());
        var rows = new ExecutionMapper().toTestExecutions(null, run);
        assertEquals("tests/other.spec.js", rows.get(6).getTestClassname());
        assertEquals("other file > works", rows.get(6).getTestMethod());
    }

    @Test
    void syntaxErrorsAreGradedAsCompilationFailures() {
        var result = adapter.toResultGradingJob("vitest", fixture("syntax-error"));
        assertTrue(result.isGraded());
        assertTrue(result.getRunnerResult().hasCompilationError());
        assertEquals(0, result.getTestsTotal());
    }

    @ParameterizedTest
    @ValueSource(strings = {"empty-report", "no-test-files"})
    void missingResultsNeverPenalizeTheStudent(String name) {
        var result = adapter.toResultGradingJob("vitest", fixture(name));
        assertFalse(result.isGraded());
        assertEquals(CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT, result.getUngradedReason());
    }

    @Test
    void aBrokenImportIsAFailedTestWhenTheWholeFileIsSelected() {
        var result = adapter.toResultGradingJob("vitest", fixture("broken-import"));
        assertTrue(result.isGraded());
        assertEquals(0, result.getRunnerResult().passedCount());
        assertEquals("generated.test.js#generated.test.js", result.getRunnerResult().getCases().get(0).getCaseId());
    }

    @Test
    void longVitestNamesFitTheDatabaseAndRetainTheirFullIdentity() {
        var body = fixture("mixed");
        var test = body.getTests().get(0);
        test.setMethodName("math > nested > " + "long case name ".repeat(8));
        body.setTests(List.of(test));
        var result = adapter.toResultGradingJob("vitest", body);
        var row = new ExecutionMapper().toTestExecutions(null, result.getRunnerResult()).get(0);
        assertEquals("generated.test.js", row.getTestClassname());
        assertEquals(70, row.getTestMethod().length());
        assertTrue(row.getFailureMessage().contains("generated.test.js#" + test.getMethodName()));
    }

    private static SandboxGradingJobPayload fixture(String name) {
        return SandboxContractFixtures.gradingJob("vitest/" + name + ".json");
    }
}
