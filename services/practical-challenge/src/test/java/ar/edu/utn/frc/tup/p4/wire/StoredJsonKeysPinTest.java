package ar.edu.utn.frc.tup.p4.wire;

import ar.edu.utn.frc.tup.p4.engine.rubric.feedback.GradingFeedbackContent;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingCodeComment;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseFailureKind;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.runner.SuiteVisibility;
import ar.edu.utn.frc.tup.p4.entities.ExecutionEntity;
import ar.edu.utn.frc.tup.p4.services.ExecutionMapper;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the JSON keys of the documents persisted as text: the runner outcome in
 * {@code executions.runner_result} and the grading feedback drafts and publications. These keys
 * are camelCase on purpose, they are not an HTTP wire contract and the snake_case rule does not
 * apply. Stored rows are read back with the same names, so renaming one here needs a data
 * migration of the existing rows, never a silent annotation change.
 */
class StoredJsonKeysPinTest {

    /** The mapper that writes the feedback documents; the service only adds read-side strictness. */
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void theRetainedRunnerOutcomeKeepsItsCamelCaseCaseKeys() {
        RunnerResult run = RunnerResult.of(null, List.of(CaseResult.builder().caseId("c1").suite("s")
                .visibility(SuiteVisibility.TESTS).passed(false).executionTimeMs(12).ramKb(2048L)
                .displayName("case: empty list").failureKind(CaseFailureKind.EXCEPTION)
                .exceptionType("IllegalStateException").errorFile("Main.java").errorMethod("solve")
                .errorLine(7).build()));
        ExecutionEntity execution = ExecutionEntity.builder().build();

        assertThat(new ExecutionMapper().retainRunnerResult(execution, run)).isTrue();

        JsonNode stored = json.readTree(execution.getRunnerResult());
        assertThat(stored.propertyNames()).contains("cases");
        assertThat(stored.get("cases").get(0).propertyNames()).containsExactlyInAnyOrder(
                "caseId", "suite", "visibility", "passed", "notExecuted", "ignored", "executionTimeMs",
                "timeUnknown", "ramKb", "timedOut", "displayName", "failureKind", "exceptionType",
                "errorFile", "errorMethod", "errorLine");
    }

    @Test
    void theStoredFeedbackContentKeepsItsCamelCaseKeys() {
        UUID commentId = UUID.randomUUID();
        GradingFeedbackContent content = new GradingFeedbackContent("Published guidance",
                List.of(new GradingFeedbackContent.CriterionFeedback("code_quality", "Split the method")),
                List.of(new GradingFeedbackContent.Comment(commentId,
                        new GradingCodeComment("code_quality", "src/Main.java", 3, 5, "Name this block"))));

        JsonNode stored = json.readTree(json.writeValueAsString(content));

        assertThat(stored.propertyNames()).containsExactlyInAnyOrder("summary", "criteria", "comments");
        assertThat(stored.get("criteria").get(0).propertyNames())
                .containsExactlyInAnyOrder("criterionId", "feedback");
        JsonNode comment = stored.get("comments").get(0);
        assertThat(comment.propertyNames()).containsExactlyInAnyOrder("commentId", "content");
        assertThat(comment.get("content").propertyNames())
                .containsExactlyInAnyOrder("criterionId", "path", "startLine", "endLine", "body");
    }
}
