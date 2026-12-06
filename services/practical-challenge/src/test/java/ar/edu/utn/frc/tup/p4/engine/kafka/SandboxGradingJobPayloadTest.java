package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.engine.runner.SuiteVisibility;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The sandbox keeps adding fields to its answers, and a payload that cannot be
 * read is not retried: it is parked in the dead letter topic and the correction
 * never completes. This pins that tolerance against a change of library
 * defaults or of the reader itself.
 */
@SuppressWarnings("PMD.CommentSize")
class SandboxGradingJobPayloadTest {

    /**
     * Answer of a completed run carrying a field this build does not model at
     * every level: the answer itself, a suite, a test and the score.
     */
    private static final String ANSWER_WITH_FUTURE_FIELDS = """
            {
              "execution_id": "exec-1",
              "status": "COMPLETED",
              "score": { "earned": 87.50, "max": 100, "weighted": true },
              "compilation": { "status": "OK", "compiler": "javac" },
              "suites": [
                { "id": "basicos", "status": "COMPLETED", "visibility": "status", "duration_ms": 1200 }
              ],
              "tests": [
                { "suite": "basicos", "class_name": "ej4.BasicTest", "method_name": "sumaPositivos",
                  "tags": ["public"], "status": "PASSED", "retries": 0 }
              ],
              "future_field": { "nested": [1, 2] }
            }
            """;

    @Test
    void readsAnAnswerThatCarriesFieldsThisBuildDoesNotModel() {
        SandboxGradingJobPayload payload = SandboxPayloadJson.MAPPER
                .readValue(ANSWER_WITH_FUTURE_FIELDS.getBytes(StandardCharsets.UTF_8),
                        SandboxGradingJobPayload.class);

        assertEquals("exec-1", payload.getExecutionId());
        assertEquals("COMPLETED", payload.getStatus());
        assertEquals("basicos", payload.getSuites().get(0).getId());
        assertEquals("status", payload.getSuites().get(0).getVisibility());
        assertEquals("sumaPositivos", payload.getTests().get(0).getMethodName());
        assertEquals("OK", payload.getCompilation().getStatus());
    }

    @Test
    void resolvesTheVisibilityTheSandboxAnswered() {
        assertEquals(SuiteVisibility.TESTS, SuiteVisibility.fromAnswered("tests"));
        assertEquals(SuiteVisibility.STATUS, SuiteVisibility.fromAnswered("Status"));
        assertEquals(SuiteVisibility.SCORE, SuiteVisibility.fromAnswered(" score "));
    }

    @Test
    void readsAMissingVisibilityAsTheContractDefault() {
        assertEquals(SuiteVisibility.TESTS, SuiteVisibility.fromAnswered(null));
        assertEquals(SuiteVisibility.TESTS, SuiteVisibility.fromAnswered("  "));
    }

    @Test
    void readsAVisibilityThisBuildDoesNotKnowAsTheMostRestrictive() {
        assertEquals(SuiteVisibility.SCORE, SuiteVisibility.fromAnswered("hidden"));
        assertEquals(SuiteVisibility.SCORE, SuiteVisibility.fromAnswered("suite"));
    }

    @Test
    void readsTheCountsAndTheScoreOfASuiteFromTheAnswer() {
        String answer = """
                {
                  "execution_id": "exec-1",
                  "status": "COMPLETED",
                  "suites": [
                    { "id": "basicos", "status": "COMPLETED", "visibility": "status",
                      "score": { "earned": 3, "max": 3 }, "passed_tests": 3, "total_tests": 3 }
                  ]
                }
                """;

        SandboxGradingJobPayload.SuitePayload suite = SandboxPayloadJson.MAPPER
                .readValue(answer.getBytes(StandardCharsets.UTF_8), SandboxGradingJobPayload.class)
                .getSuites().get(0);

        assertEquals(3, suite.getPassedTests().intValue());
        assertEquals(3, suite.getTotalTests().intValue());
        assertEquals(0, new BigDecimal("3").compareTo(suite.getScore().getEarned()));
        assertTrue(suite.isApproved());
    }

    @Test
    void aSuiteThatDidNotPassEveryTestIsNotApproved() {
        assertFalse(suite("COMPLETED", 2, 3).isApproved());
    }

    @Test
    void aSuiteThatEvaluatedNothingIsNotApprovedEvenWhenItCompleted() {
        assertFalse(suite("COMPLETED", 0, 0).isApproved());
    }

    @Test
    void aSuiteThatDidNotCompleteIsNotApproved() {
        assertFalse(suite("TIMEOUT", 3, 3).isApproved());
        assertFalse(suite("OOM", 3, 3).isApproved());
    }

    @Test
    void aSuiteWithoutCountsIsNotApproved() {
        SandboxGradingJobPayload.SuitePayload suite = SandboxGradingJobPayload.SuitePayload.builder()
                .id("basicos").status("COMPLETED").build();

        assertFalse(suite.isApproved());
        assertFalse(suite("COMPLETED", 3, null).isApproved());
        assertFalse(suite("COMPLETED", null, 3).isApproved());
    }

    private static SandboxGradingJobPayload.SuitePayload suite(String status, Integer passed, Integer total) {
        return SandboxGradingJobPayload.SuitePayload.builder().id("basicos").status(status)
                .passedTests(passed).totalTests(total).build();
    }
}
