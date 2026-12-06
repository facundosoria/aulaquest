package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.engine.runner.ComponentOutcome;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The answer of a multi-component run (Sandbox schema version 3): the root {@code components[]} says what
 * happened to each selected component, and the attempt is read from them.
 */
class SandboxResultAdapterComponentsTest {

    private static final String EXECUTION_ID = "550e8400-e29b-41d4-a716-446655440000";

    private static final String COMPLETED = "COMPLETED";

    /** What the base commit stores for {@link #legacyAnswer()}, captured from it, not from this code. */
    private static final String LEGACY_STORED_JSON = "{\"cases\":[{\"caseId\":\"Tests#ok\",\"displayName\":\"ok\",\"errorFile\":null,\"errorLine\":null,\""
            + "errorMethod\":null,\"exceptionType\":null,\"executionTimeMs\":0,\"failureKind\":null,\"ignored\":fal"
            + "se,\"notExecuted\":false,\"passed\":true,\"ramKb\":null,\"suite\":\"basic\",\"timeUnknown\":true,\"t"
            + "imedOut\":false,\"visibility\":\"TESTS\"},{\"caseId\":\"Tests#bad\",\"displayName\":\"bad\",\"errorF"
            + "ile\":null,\"errorLine\":null,\"errorMethod\":null,\"exceptionType\":null,\"executionTimeMs\":0,\"fa"
            + "ilureKind\":\"WRONG_OUTPUT\",\"ignored\":false,\"notExecuted\":false,\"passed\":false,\"ramKb\":null"
            + ",\"suite\":\"basic\",\"timeUnknown\":true,\"timedOut\":false,\"visibility\":\"TESTS\"}],\"compilatio"
            + "nError\":null,\"correctnessScore\":50.00,\"metrics\":{\"avgExecutionTimeMs\":null,\"avgRamKb\":null,"
            + "\"timedOutCount\":0},\"performanceApplicable\":false,\"suites\":[{\"id\":\"basic\",\"visibility\":\""
            + "TESTS\",\"approved\":false,\"earned\":1,\"max\":2}]}";

    private final SandboxResultAdapter adapter = new SandboxResultAdapter();

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void anAnswerWithoutComponentsStoresExactlyWhatItStoredBefore() {
        String stored = json.writeValueAsString(adapter.toResultGradingJob(EXECUTION_ID, legacyAnswer()).getRunnerResult());

        assertThat(stored).isEqualTo(LEGACY_STORED_JSON);
    }

    @Test
    void anEmptyComponentListIsReadAsAnAnswerWithoutComponents() {
        SandboxGradingJobPayload body = legacyAnswer();
        body.setComponents(List.of());

        assertThat(json.writeValueAsString(adapter.toResultGradingJob(EXECUTION_ID, body).getRunnerResult()))
                .isEqualTo(LEGACY_STORED_JSON);
    }

    @Test
    void aComponentWithoutScoreCountsAsZero() {
        SandboxGradingJobPayload body = answerOfApiWithTests(null, null,
                component("api", COMPLETED, "OK", null, score(5, 10)),
                component("web", COMPLETED, "FAILED", "Vitest could not build", null));

        RunnerResult run = adapter.toResultGradingJob(EXECUTION_ID, body).getRunnerResult();

        assertThat(run.getCorrectnessScore()).isEqualByComparingTo("50.00");
        ComponentOutcome web = run.getComponents().get(1);
        assertThat(web.earned()).isEqualByComparingTo("0");
        assertThat(web.max()).isEqualByComparingTo("0");
    }

    @Test
    void theRootScoreWinsOverTheSumOfTheComponents() {
        SandboxGradingJobPayload body = answerOfApiWithTests(score(5, 20), null,
                component("api", COMPLETED, "OK", null, score(5, 10)),
                component("web", COMPLETED, "FAILED", "Vitest could not build", null));

        assertThat(adapter.toResultGradingJob(EXECUTION_ID, body).getRunnerResult().getCorrectnessScore())
                .isEqualByComparingTo("25.00");
    }

    @Test
    void noComponentCompiledIsGradeZeroInsteadOfNotGraded() {
        SandboxGradingJobPayload body = answer(null,
                component("api", COMPLETED, "FAILED", "Java compilation failed", null),
                component("web", COMPLETED, "FAILED", "Vitest could not build", null));
        body.setCompilation(new SandboxGradingJobPayload.CompilationPayload("FAILED", "no selected component compiled"));

        SandboxResult result = adapter.toResultGradingJob(EXECUTION_ID, body);

        assertThat(result.isGraded()).isTrue();
        assertThat(result.getRunnerResult().hasCompilationError()).isTrue();
        assertThat(result.getRunnerResult().getCorrectnessScore()).isEqualByComparingTo("0");
        assertThat(result.getRunnerResult().getComponents()).extracting(ComponentOutcome::compilationStatus)
                .containsExactly(ComponentOutcome.COMPILATION_FAILED, ComponentOutcome.COMPILATION_FAILED);
    }

    @Test
    void noComponentCompiledIsGradeZeroEvenWhenSuitesAreReported() {
        SandboxGradingJobPayload body = answer(null,
                component("api", COMPLETED, "FAILED", "Java compilation failed", null));
        body.setCompilation(new SandboxGradingJobPayload.CompilationPayload("FAILED", "no selected component compiled"));
        body.setSuites(List.of(suite("api-basic", "api", score(0, 10))));

        SandboxResult result = adapter.toResultGradingJob(EXECUTION_ID, body);

        assertThat(result.isGraded()).isTrue();
        assertThat(result.getRunnerResult().hasCompilationError()).isTrue();
    }

    @Test
    void noHiddenTestsHasItsOwnStateAndScoresZeroBesideAComponentThatCompiled() {
        SandboxGradingJobPayload body = answerOfApiWithTests(score(10, 10), null,
                component("api", COMPLETED, "OK", null, score(10, 10)),
                component("web", COMPLETED, "FAILED", "no_hidden_tests", score(3, 3)));

        SandboxResult result = adapter.toResultGradingJob(EXECUTION_ID, body);

        assertThat(result.isGraded()).isTrue();
        assertThat(result.getRunnerResult().hasCompilationError()).isFalse();
        ComponentOutcome web = result.getRunnerResult().getComponents().get(1);
        assertThat(web.status()).isEqualTo(COMPLETED);
        assertThat(web.compilationStatus()).isEqualTo(ComponentOutcome.COMPILATION_NO_HIDDEN_TESTS);
        assertThat(web.compilationReason()).isEqualTo(ComponentOutcome.REASON_NO_HIDDEN_TESTS);
        assertThat(web.earned()).isEqualByComparingTo("0");
    }

    @Test
    void onlyNoHiddenTestsIsGradeZeroAndDoesNotSayItFailedToCompile() {
        SandboxGradingJobPayload body = answer(null,
                component("api", COMPLETED, "FAILED", "no_hidden_tests", null));

        SandboxResult result = adapter.toResultGradingJob(EXECUTION_ID, body);

        assertThat(result.isGraded()).isTrue();
        assertThat(result.getRunnerResult().getCorrectnessScore()).isEqualByComparingTo("0");
        assertThat(result.getRunnerResult().getCompilationError()).doesNotContainIgnoringCase("compile");
        assertThat(result.getRunnerResult().getComponents().get(0).compilationStatus())
                .isEqualTo(ComponentOutcome.COMPILATION_NO_HIDDEN_TESTS);
    }

    @Test
    void aComponentThatFailedToCompileDoesNotMakeTheAttemptNotGraded() {
        SandboxGradingJobPayload body = answerOfApiWithTests(score(10, 20), "OK",
                component("api", COMPLETED, "OK", null, score(10, 10)),
                component("web", COMPLETED, "FAILED", "src/app.ts(3,1): secret compiler line", null));

        SandboxResult result = adapter.toResultGradingJob(EXECUTION_ID, body);

        assertThat(result.isGraded()).isTrue();
        assertThat(result.getRunnerResult().hasCompilationError()).isFalse();
        assertThat(result.getRunnerResult().getCases()).isNotEmpty();
        assertThat(result.getRunnerResult().getSuites().get(0).componentId()).isEqualTo("api");
        ComponentOutcome web = result.getRunnerResult().getComponents().get(1);
        assertThat(web.compilationReason()).isEqualTo(ComponentOutcome.REASON_COMPILATION_FAILED);
        assertThat(json.writeValueAsString(result.getRunnerResult())).doesNotContain("secret compiler line");
    }

    @Test
    void aTimedOutComponentIsNotReportedAsACompilationFailure() {
        SandboxGradingJobPayload body = answerOfApiWithTests(score(10, 20), "OK",
                component("api", COMPLETED, "OK", null, score(10, 10)),
                component("web", "TIMEOUT", "FAILED", "TIMEOUT", null));

        ComponentOutcome web = adapter.toResultGradingJob(EXECUTION_ID, body).getRunnerResult().getComponents().get(1);

        assertThat(web.status()).isEqualTo("TIMEOUT");
        assertThat(web.compilationStatus()).isNull();
        assertThat(web.compilationReason()).isNull();
    }

    @Test
    void everyComponentTimedOutIsACutShortRunAndNotACompilationFailure() {
        SandboxGradingJobPayload body = answer(null, component("api", "TIMEOUT", "FAILED", "TIMEOUT", null));

        RunnerResult run = adapter.toResultGradingJob(EXECUTION_ID, body).getRunnerResult();

        assertThat(run.hasCompilationError()).isFalse();
        assertThat(run.getCases().get(0).isTimedOut()).isTrue();
        assertThat(run.getCorrectnessScore()).isEqualByComparingTo("0");
        assertThat(run.getComponents()).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"INFRA_ERROR", "INTERNAL_ERROR", "FUTURE_STATE", " "})
    void aComponentInfrastructureFailureWithholdsTheWholeGrade(String status) {
        SandboxGradingJobPayload body = answerOfApiWithTests(score(10, 20), "OK",
                component("api", COMPLETED, "OK", null, score(10, 10)),
                component("web", status, "FAILED", status, null));

        assertWithheld(adapter.toResultGradingJob(EXECUTION_ID, body));
    }

    @Test
    void aWholeJobInfrastructureFailureWithholdsTheGrade() {
        SandboxGradingJobPayload body = SandboxGradingJobPayload.builder().status("INFRA_ERROR").build();

        assertWithheld(adapter.toResultGradingJob(EXECUTION_ID, body));
    }

    @Test
    void aComponentThatCannotBeReadWithholdsTheGrade() {
        SandboxGradingJobPayload nullElement = answerOfApiWithTests(score(10, 20), "OK",
                component("api", COMPLETED, "OK", null, score(10, 10)));
        nullElement.setComponents(Arrays.asList(nullElement.getComponents().get(0), null));
        assertWithheld(adapter.toResultGradingJob(EXECUTION_ID, nullElement));

        assertWithheld(adapter.toResultGradingJob(EXECUTION_ID, answerOfApiWithTests(score(10, 20), "OK",
                component(" ", COMPLETED, "OK", null, score(10, 10)))));
        assertWithheld(adapter.toResultGradingJob(EXECUTION_ID, answerOfApiWithTests(score(10, 20), "OK",
                component("api", COMPLETED, "FUTURE", null, score(10, 10)))));
    }

    @Test
    void aComponentThatDidNotCompileBesideOneThatDidFailsTheBugFixBaselineInsteadOfShrinkingIt() {
        // The answer of a Spring Boot + TypeScript bug-fixing draft (issue #675): the root compilation says OK,
        // the backend suites ran and one of them detects the bug, and the frontend did not type-check, so its
        // suite is missing from the answer.
        SandboxGradingJobPayload body = answer(score(30, 100),
                component("api", COMPLETED, "OK", null, score(30, 50)),
                component("web", COMPLETED, "FAILED", "the TypeScript files failed type checking", null));
        body.setCompilation(new SandboxGradingJobPayload.CompilationPayload("OK"));
        body.setSuites(List.of(suite("boundary", "api", score(0, 20)), suite("rules", "api", score(30, 30))));
        body.setTests(List.of(test("boundary", "atTheThreshold", "FAILED"), test("rules", "emptyCart", "PASSED")));

        RunnerResult run = adapter.toResultGradingJob(EXECUTION_ID, body).getRunnerResult();

        assertThat(run.hasCompilationError()).isFalse();
        assertThat(run.uncompiledComponents()).contains("component web");
        ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineOutcome baseline =
                ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineOutcome.of(run);
        assertThat(baseline.status()).isEqualTo(ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineStatus.FAILED);
        assertThat(baseline.reason()).isEqualTo(
                ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineOutcome.COMPILATION_PREFIX + "component web");
    }

    private static void assertWithheld(SandboxResult result) {
        assertThat(result.isGraded()).isFalse();
        assertThat(result.getRunnerResult()).isNull();
        assertThat(result.getUngradedReason()).isEqualTo(CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT);
    }

    private static SandboxGradingJobPayload legacyAnswer() {
        return SandboxGradingJobPayload.builder().status(COMPLETED).score(score(1, 2))
                .suites(List.of(SandboxGradingJobPayload.SuitePayload.builder().id("basic").status(COMPLETED)
                        .visibility("tests").score(score(1, 2)).passedTests(1).totalTests(2).build()))
                .tests(List.of(test("basic", "ok", "PASSED"), test("basic", "bad", "FAILED")))
                .build();
    }

    private static SandboxGradingJobPayload answerOfApiWithTests(SandboxGradingJobPayload.ScorePayload root,
            String rootCompilation, SandboxGradingJobPayload.ComponentPayload... components) {
        SandboxGradingJobPayload body = answer(root, components);
        body.setCompilation(rootCompilation == null ? null : new SandboxGradingJobPayload.CompilationPayload(rootCompilation));
        body.setSuites(List.of(suite("api-basic", "api", score(10, 10))));
        body.setTests(List.of(test("api-basic", "ok", "PASSED")));
        return body;
    }

    private static SandboxGradingJobPayload answer(SandboxGradingJobPayload.ScorePayload root,
            SandboxGradingJobPayload.ComponentPayload... components) {
        return SandboxGradingJobPayload.builder().status(COMPLETED).score(root).suites(List.of()).tests(List.of())
                .components(List.of(components)).build();
    }

    private static SandboxGradingJobPayload.ComponentPayload component(String id, String status, String compilation,
            String reason, SandboxGradingJobPayload.ScorePayload score) {
        return SandboxGradingJobPayload.ComponentPayload.builder().componentId(id).status(status)
                .compilation(new SandboxGradingJobPayload.CompilationPayload(compilation, reason)).score(score).build();
    }

    private static SandboxGradingJobPayload.SuitePayload suite(String id, String componentId,
            SandboxGradingJobPayload.ScorePayload score) {
        return SandboxGradingJobPayload.SuitePayload.builder().id(id).componentId(componentId).status(COMPLETED)
                .score(score).passedTests(1).totalTests(1).build();
    }

    private static SandboxGradingJobPayload.TestPayload test(String suite, String method, String status) {
        return SandboxGradingJobPayload.TestPayload.builder().suite(suite).className("Tests").methodName(method)
                .status(status).build();
    }

    private static SandboxGradingJobPayload.ScorePayload score(long earned, long max) {
        return new SandboxGradingJobPayload.ScorePayload(BigDecimal.valueOf(earned), BigDecimal.valueOf(max));
    }
}
