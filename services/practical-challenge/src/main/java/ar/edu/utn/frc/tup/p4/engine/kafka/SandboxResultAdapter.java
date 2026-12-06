package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.engine.runner.CaseFailureKind;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.ComponentOutcome;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.runner.SuiteOutcome;
import ar.edu.utn.frc.tup.p4.engine.runner.SuiteVisibility;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;

import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Anticorruption layer between the sandbox and the engine: the only class that
 * knows the shape of the completion notice ({@link SandboxExecutionCompletedPayload})
 * and of the body of the claim check ({@link SandboxExecutionResultPayload}).
 * It validates them and turns them into the engine's own terms. The runner
 * ({@code java21-junit}) answers with the raw exit code of the tool that ran
 * ({@code javac}, {@code JUnit}), not with a code the engine can read on its
 * own, so what decides the outcome of a {@code COMPLETED} run is whether the
 * reports carry test cases, not the exit code itself:
 * <ul>
 *   <li>reports with at least one case: the suite ran, whatever the exit code
 *   says; pass/fail comes from the {@code TEST-*.xml} reports.</li>
 *   <li>no case in the reports and a non-zero exit code: the solution does not
 *   compile ({@code stderr} is the feedback).</li>
 *   <li>no case in the reports and exit code {@code 0}: the run ended before the
 *   tests could run (renamed report, all skipped, empty suite); not graded and
 *   blamed on the environment, never on the student.</li>
 * </ul>
 * The last case is deterministic, so it is not left {@code PARTIAL} for a retry.
 */
@Slf4j
@Component
@NoArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class SandboxResultAdapter {

    /**
     * The exit code of a run whose reports have no test case is read as "ended
     * before the tests could run" instead of "does not compile".
     */
    private static final int EXIT_SUITE_RAN = 0;

    /**
     * Compiler message used when the sandbox says it did not compile but gives no output.
     */
    private static final String UNKNOWN_COMPILATION_ERROR = "The solution did not compile.";

    /**
     * Message of a multi-component run with nothing to grade because no selected component has hidden tests.
     */
    private static final String NO_HIDDEN_TESTS_ERROR = "None of the selected components has hidden tests: nothing was "
            + "graded and the grade is 0.";

    /**
     * Feedback of an environment failure: the student did nothing wrong.
     */
    private static final String ENVIRONMENT_FEEDBACK = "Error del entorno: no se pudo ejecutar la suite de pruebas del "
            + "desafío. No es tu culpa: tu intento no se calificó y el profesor lo va a revisar.";

    /**
     * Detail appended when the run finished without reporting any test result.
     */
    private static final String NO_TEST_RESULTS_DETAIL = " (la ejecución no informó resultados de pruebas)";

    /**
     * Id of the only case of a run that was cut short, which has no per-test report.
     */
    private static final String CUT_SHORT_CASE_ID = "execution";

    /**
     * Prefix of the id of the case that stands for a whole suite of a grading-job answer.
     */
    private static final String SUITE_CASE_PREFIX = "suite:";

    /**
     * Public status of a run that has not started.
     */
    private static final String STATUS_QUEUED = "QUEUED";

    /**
     * Public status of a run in progress.
     */
    private static final String STATUS_RUNNING = "RUNNING";

    /** Highest correctness score. */
    private static final BigDecimal MAX_SCORE = BigDecimal.valueOf(100);

    /** Decimal places used by dimension scores. */
    private static final int SCORE_SCALE = 2;

    /**
     * Reads the JUnit reports of a finished run.
     */
    private final JunitReportParser reportParser = new JunitReportParser();

    /**
     * Terminal status codes used in v2 normalized results.
     */
    private static final class StatusCode {
        /** COMPLETED status. */
        private static final String COMPLETED = "COMPLETED";
        /** TIMEOUT status. */
        private static final String TIMEOUT = "TIMEOUT";
        /** OOM status. */
        private static final String OOM = "OOM";
        /** INFRA_ERROR status. */
        private static final String INFRA_ERROR = "INFRA_ERROR";
        /** MEMORY_LIMIT alias. */
        private static final String MEMORY_LIMIT_ALIAS = "MEMORY_LIMIT";
        /** INTERNAL_ERROR alias. */
        private static final String INTERNAL_ERROR_ALIAS = "INTERNAL_ERROR";

        /** Utility class, no instantiation. */
        private StatusCode() {
            throw new AssertionError("Cannot instantiate StatusCode");
        }
    }

    /**
     * Test state codes used in v2 normalized results.
     */
    private static final class TestState {
        /** PASSED state. */
        private static final String PASSED = "PASSED";
        /** FAILED state. */
        private static final String FAILED = "FAILED";
        /** ERROR state. */
        private static final String ERROR = "ERROR";
        /** SKIPPED state. */
        private static final String SKIPPED = "SKIPPED";
        /** NOT_RUN state. */
        private static final String NOT_RUN = "NOT_RUN";

        /** Utility class, no instantiation. */
        private TestState() {
            throw new AssertionError("Cannot instantiate TestState");
        }
    }

    /**
     * Validates a completion notice.
     * @param payload the payload of the {@code EXECUTION_COMPLETED} event
     * @return the notice, with the execution id in canonical form
     * @throws InvalidSandboxResultException if the id is not a UUID or the status is not a terminal one
     */
    public SandboxExecutionNotice toNotice(SandboxExecutionCompletedPayload payload) {
        if (payload == null) {
            throw new InvalidSandboxResultException("The event has no payload");
        }
        return new SandboxExecutionNotice(executionIdOf(payload.getExecutionId()), statusOf(payload.getStatus()),
                payload.getAttemptId());
    }

    /**
     * Turns the body of the claim check into the engine's own terms.
     * @param executionId the id of the run the body belongs to
     * @param body the answer of {@code GET /api/sandbox/executions/{executionId}}
     * @return the result, ready to be aggregated, or one that carries the reason it cannot be graded
     * @throws InvalidSandboxResultException if the body cannot be understood
     */
    public SandboxResult toResult(String executionId, SandboxExecutionResultPayload body) {
        if (body == null) {
            throw new InvalidSandboxResultException("The result of " + executionId + " has no body");
        }
        SandboxExecutionResultPayload.ResultPayload output = body.getResult();
        if (output == null || output.getExitCode() == null) {
            throw new InvalidSandboxResultException("The result does not carry an exit code");
        }
        List<CaseResult> cases = casesOf(output);
        if (!cases.isEmpty()) {
            return result(executionId, RunnerResult.of(null, cases), cases.size());
        }
        if (output.getExitCode() != EXIT_SUITE_RAN) {
            return result(executionId, notCompiled(output), 0);
        }
        // A report with no cases does not prove the student ended the JVM: it is an
        // environment problem and it is not blamed on the student.
        log.warn("Run {} exited 0 but its reports have no test cases (renamed report, all skipped or empty "
                + "suite): not graded, environment problem ({})", executionId,
                CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT);
        return ungraded(executionId, ENVIRONMENT_FEEDBACK + NO_TEST_RESULTS_DETAIL,
                CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT);
    }

    /**
     * Adds the correlation key carried by the completion notice to a fetched result.
     * @param result the fetched sandbox result
     * @param attemptId the correlation key or attempt id
     * @return the sandbox result with the correlation key attached
     */
    public SandboxResult withAttemptId(SandboxResult result, String attemptId) {
        return SandboxResult.builder().sandboxExecutionId(result.getSandboxExecutionId()).attemptId(attemptId)
                .runnerResult(result.getRunnerResult()).testsTotal(result.getTestsTotal())
                .ungradedFeedback(result.getUngradedFeedback()).ungradedReason(result.getUngradedReason()).build();
    }

    /**
     * Builds the result of a run the sandbox itself failed ({@code INTERNAL_ERROR} or
     * {@code INFRA_ERROR}). The sandbox did answer, but nothing about the student's code can be
     * graded, so the correction is closed as an environment failure: it is not a retry that was
     * exhausted, and retrying would not help.
     * @param executionId the id of the run that failed inside the sandbox
     * @return the not-graded result, with the environment reason and feedback
     */
    public SandboxResult environmentFailure(String executionId) {
        return ungraded(executionId, ENVIRONMENT_FEEDBACK, CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT);
    }

    /**
     * Builds the result of a run the sandbox cut short for exceeding its time
     * or memory budget. The student's code is to blame, so it is graded: no test
     * is known to have passed, and the one case is flagged as aborted (timed out,
     * with the {@link CaseFailureKind#TIMEOUT} kind the feedback reads) so the
     * performance dimension scores it as such and the student gets the same
     * timeout message as after a local run.
     * @param executionId the id of the run
     * @return the result, with a single aborted case
     */
    public SandboxResult cutShort(String executionId) {
        return result(executionId, RunnerResult.fromSandbox(null, List.of(abortedCase()), BigDecimal.ZERO), 0);
    }

    private static CaseResult abortedCase() {
        return CaseResult.builder().caseId(CUT_SHORT_CASE_ID).passed(false).timedOut(true).timeUnknown(true)
                .failureKind(CaseFailureKind.TIMEOUT).build();
    }

    private String executionIdOf(String executionId) {
        if (executionId == null || executionId.isBlank()) {
            throw new InvalidSandboxResultException("The event has no execution id");
        }
        try {
            return UUID.fromString(executionId.trim()).toString();
        } catch (IllegalArgumentException notAUuid) {
            throw new InvalidSandboxResultException("The execution id is not a UUID: " + executionId, notAUuid);
        }
    }

    private SandboxExecutionStatus statusOf(String status) {
        if (status == null || status.isBlank()) {
            throw new InvalidSandboxResultException("The event has no status");
        }
        try {
            return SandboxExecutionStatus.valueOf(status.trim());
        } catch (IllegalArgumentException unknown) {
            throw new InvalidSandboxResultException("The status is not a terminal one: " + status, unknown);
        }
    }

    private List<CaseResult> casesOf(SandboxExecutionResultPayload.ResultPayload output) {
        List<CaseResult> cases = new ArrayList<>();
        if (output.getReports() != null) {
            for (SandboxExecutionResultPayload.ReportPayload report : output.getReports()) {
                if (report != null && reportParser.isReport(report.getName())) {
                    cases.addAll(reportParser.parse(report.getName(), report.getContent()));
                }
            }
        }
        return cases;
    }

    private SandboxResult result(String executionId, RunnerResult runnerResult, int testsTotal) {
        return SandboxResult.builder()
                .sandboxExecutionId(executionId)
                .runnerResult(runnerResult)
                .testsTotal(testsTotal)
                .build();
    }

    private SandboxResult ungraded(String executionId, String feedback, CorrectionReason reason) {
        return SandboxResult.builder().sandboxExecutionId(executionId).ungradedFeedback(feedback)
                .ungradedReason(reason).build();
    }

    private RunnerResult notCompiled(SandboxExecutionResultPayload.ResultPayload output) {
        String error = output.getStderr();
        return RunnerResult.of(error == null || error.isBlank() ? UNKNOWN_COMPILATION_ERROR : error, List.of());
    }

    /**
     * Turns the normalized v2 result into the engine's own terms. Fail-closed:
     * unknown states, missing data, or unsupported schema versions are rejected
     * and parked for teacher review, never graded or silently dropped.
     * @param executionId the id of the run the body belongs to
     * @param body the normalized v2 answer of the sandbox
     * @return the result, ready to be aggregated, or one that carries the reason it cannot be graded
     * @throws InvalidSandboxResultException if the body or schema version is not supported
     */
    public SandboxResult toResultV2(String executionId, SandboxNormalizedResultPayload body) {
        validateV2Body(executionId, body);
        String status = normalizeStatus(body.getStatus());
        if (status == null) {
            throw new InvalidSandboxResultException("The result has no status");
        }
        // Handle terminal statuses
        if (StatusCode.TIMEOUT.equals(status) || StatusCode.OOM.equals(status)) {
            return cutShort(executionId);
        } else if (!StatusCode.COMPLETED.equals(status)) {
            log.warn("Run {} has unexpected status: {}", executionId, body.getStatus());
            return ungraded(executionId, ENVIRONMENT_FEEDBACK, CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT);
        }
        // Status is COMPLETED: check compilation
        boolean compiled = isCompiled(body);
        if (!compiled) {
            String compilationError = inferCompilationError(body);
            return result(executionId, RunnerResult.of(compilationError, List.of()), 0);
        }
        // Map test cases
        List<CaseResult> cases = casesOfV2(body);
        if (cases.isEmpty()) {
            log.warn("Run {} exited successfully but its tests list is empty (renamed report, all skipped or empty "
                    + "suite): not graded, environment problem ({})", executionId,
                    CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT);
            return ungraded(executionId, ENVIRONMENT_FEEDBACK + NO_TEST_RESULTS_DETAIL,
                    CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT);
        }
        List<SuiteOutcome> suites = body.getSuites() == null ? List.of() : body.getSuites().stream()
                .map(suite -> new SuiteOutcome(suite.getId(), SuiteVisibility.TESTS, null, null, null,
                        "SUCCESS".equalsIgnoreCase(suite.getStatus())
                                || "FAILURE".equalsIgnoreCase(suite.getStatus())
                                || StatusCode.COMPLETED.equalsIgnoreCase(suite.getStatus())))
                .toList();
        return result(executionId, RunnerResult.of(null, cases).withSuites(suites), cases.size());
    }

    private void validateV2Body(String executionId, SandboxNormalizedResultPayload body) {
        if (body == null) {
            throw new InvalidSandboxResultException("The result of " + executionId + " has no body");
        }
        if (body.getSchemaVersion() <= 0 || body.getSchemaVersion() > 1) {
            throw new InvalidSandboxResultException("Unsupported schema version: " + body.getSchemaVersion());
        }
        // Fail-closed: if suites list has null elements, reject (malformed payload)
        if (body.getSuites() != null) {
            for (SandboxNormalizedResultPayload.SuitePayload suite : body.getSuites()) {
                if (suite == null) {
                    throw new InvalidSandboxResultException("The result has malformed suites: null element");
                }
            }
        }
    }

    private String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        String normalized = status.trim().toUpperCase(Locale.ROOT);
        if (StatusCode.MEMORY_LIMIT_ALIAS.equals(normalized)) {
            return StatusCode.OOM;
        } else if (StatusCode.INTERNAL_ERROR_ALIAS.equals(normalized)) {
            return StatusCode.INFRA_ERROR;
        }
        return normalized;
    }

    @SuppressWarnings("PMD.SimplifyBooleanReturns")
    private boolean isCompiled(SandboxNormalizedResultPayload body) {
        if (body.getCompiled() != null) {
            return body.getCompiled();
        }
        // Infer: no compilation if tests are empty and some suite is in error
        List<SandboxNormalizedResultPayload.TestPayload> tests = body.getTests();
        if (tests != null && !tests.isEmpty()) {
            return true;
        }
        return hasSuiteWithoutError(body.getSuites());
    }

    @SuppressWarnings("PMD.SimplifyBooleanReturns")
    private boolean hasSuiteWithoutError(List<SandboxNormalizedResultPayload.SuitePayload> suites) {
        if (suites == null) {
            return true;
        }
        return !hasErrorSuite(suites);
    }

    private boolean hasErrorSuite(List<SandboxNormalizedResultPayload.SuitePayload> suites) {
        for (SandboxNormalizedResultPayload.SuitePayload suite : suites) {
            if (suite != null && suite.getStatus() != null) {
                String suiteStatus = suite.getStatus().trim().toUpperCase(Locale.ROOT);
                if (suiteStatus.contains("ERROR")) {
                    return true;
                }
            }
        }
        return false;
    }

    private String inferCompilationError(SandboxNormalizedResultPayload body) {
        List<SandboxNormalizedResultPayload.SuitePayload> suites = body.getSuites();
        if (suites != null) {
            for (SandboxNormalizedResultPayload.SuitePayload suite : suites) {
                if (suite != null && suite.getStatus() != null) {
                    String suiteStatus = suite.getStatus().trim().toUpperCase(Locale.ROOT);
                    if (suiteStatus.contains("ERROR")) {
                        return UNKNOWN_COMPILATION_ERROR;
                    }
                }
            }
        }
        return UNKNOWN_COMPILATION_ERROR;
    }

    private List<CaseResult> casesOfV2(SandboxNormalizedResultPayload body) {
        List<CaseResult> cases = new ArrayList<>();
        List<SandboxNormalizedResultPayload.TestPayload> tests = body.getTests();
        if (tests != null) {
            for (SandboxNormalizedResultPayload.TestPayload test : tests) {
                if (test != null) {
                    CaseResult caseResult = mapTestToCase(test);
                    cases.add(caseResult);
                }
            }
        }
        return cases;
    }

    /**
     * Turns the grading-job answer of the sandbox (the one it returns for an execution created from
     * repository references) into the engine's own terms. Fail-closed like {@link #toResultV2}.
     * <ul>
     *   <li>{@code TIMEOUT} and {@code MEMORY_LIMIT}: the run was cut short, graded as one aborted case.</li>
     *   <li>{@code INTERNAL_ERROR}: a failure of the sandbox, never a zero; not graded.</li>
     *   <li>{@code QUEUED} and {@code RUNNING}: not final yet, reported as unavailable so it is retried.</li>
     *   <li>{@code COMPLETED}: every test is one case; a suite that timed out or ran out of memory reports
     *   no test, so it is one aborted case, and a suite in error is one failed case. Explicit compilation
     *   evidence takes precedence; empty lists alone never prove that the student's code did not compile.</li>
     * </ul>
     * Weighted correctness comes from the validated score; cases supply feedback, not the grading denominator.
     * Performance is not applicable until per-test timings are provided and calibrated.
     * @param executionId the id of the run the body belongs to
     * @param body the grading-job answer of the sandbox
     * @return the result, ready to be aggregated, or one that carries the reason it cannot be graded
     * @throws InvalidSandboxResultException if the body cannot be understood
     * @throws SandboxResultUnavailableException if the run has not finished
     */
    public SandboxResult toResultGradingJob(String executionId, SandboxGradingJobPayload body) {
        validateGradingJobBody(executionId, body);
        String status = body.getStatus().trim().toUpperCase(Locale.ROOT);
        switch (status) {
            case StatusCode.COMPLETED:
                return completedGradingJob(executionId, body);
            case StatusCode.TIMEOUT:
            case StatusCode.MEMORY_LIMIT_ALIAS:
            case StatusCode.OOM:
                return cutShort(executionId);
            case StatusCode.INTERNAL_ERROR_ALIAS:
            case StatusCode.INFRA_ERROR:
                log.warn("Run {} failed inside the sandbox: not graded", executionId);
                return ungraded(executionId, ENVIRONMENT_FEEDBACK, CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT);
            case STATUS_QUEUED:
            case STATUS_RUNNING:
                throw new SandboxResultUnavailableException("The run " + executionId + " is still " + status);
            default:
                throw new InvalidSandboxResultException("The status is not a known one: " + body.getStatus());
        }
    }

    private void validateGradingJobBody(String executionId, SandboxGradingJobPayload body) {
        if (body == null) {
            throw new InvalidSandboxResultException("The result of " + executionId + " has no body");
        }
        if (body.getStatus() == null || body.getStatus().isBlank()) {
            throw new InvalidSandboxResultException("The result has no status");
        }
        if (body.getExecutionId() != null && !executionId.equals(body.getExecutionId())) {
            throw new InvalidSandboxResultException("The result belongs to another execution");
        }
        if (hasNullElement(body.getSuites()) || hasNullElement(body.getTests())) {
            throw new InvalidSandboxResultException("The result has malformed suites or tests: null element");
        }
    }

    private boolean hasNullElement(List<?> elements) {
        return elements != null && elements.stream().anyMatch(Objects::isNull);
    }

    private SandboxResult completedGradingJob(String executionId, SandboxGradingJobPayload body) {
        if (hasElements(body.getComponents())) {
            return completedByComponents(executionId, body);
        }
        String compilationStatus = body.getCompilation() == null ? null : body.getCompilation().getStatus();
        if (compilationStatus != null && !compilationStatus.isBlank()) {
            compilationStatus = compilationStatus.trim().toUpperCase(Locale.ROOT);
            if (TestState.FAILED.equals(compilationStatus)) {
                if (hasElements(body.getSuites()) || hasElements(body.getTests())) {
                    return ungraded(executionId, ENVIRONMENT_FEEDBACK,
                            CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT);
                }
                return result(executionId, RunnerResult.fromSandbox(UNKNOWN_COMPILATION_ERROR, List.of(), null), 0);
            }
            if (!"OK".equals(compilationStatus)) {
                log.warn("Run {} has an unsupported compilation status: not graded", executionId);
                return ungraded(executionId, ENVIRONMENT_FEEDBACK, CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT);
            }
        }
        return gradingJobCases(executionId, body, null);
    }

    /**
     * A multi-component answer is read from its components and not from its root compilation: one
     * component that did not compile, or has no hidden tests, never voids what another one earned.
     * @param executionId the id of the run
     * @param body the answer, with at least one component
     * @return the result, or one that withholds the whole grade
     */
    private SandboxResult completedByComponents(String executionId, SandboxGradingJobPayload body) {
        SandboxComponentResults components = SandboxComponentResults.read(body.getComponents());
        if (components.isWithheld()) {
            log.warn("Run {} has a component that failed in the infrastructure or cannot be read: whole grade withheld",
                    executionId);
            return ungraded(executionId, ENVIRONMENT_FEEDBACK, CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT);
        }
        List<ComponentOutcome> outcomes = components.componentOutcomes();
        if (components.hasCompiled()) {
            return gradingJobCases(executionId, body, components);
        }
        if (components.hasCompilationFailure()) {
            return nothingCompiled(executionId, body, UNKNOWN_COMPILATION_ERROR, outcomes);
        }
        if (components.hasCutShort()) {
            return result(executionId, RunnerResult.fromSandbox(null, List.of(abortedCase()), BigDecimal.ZERO,
                    suiteOutcomes(body.getSuites()), outcomes), 0);
        }
        if (components.hasUnknownCompilation()) {
            return gradingJobCases(executionId, body, components);
        }
        return nothingCompiled(executionId, body, NO_HIDDEN_TESTS_ERROR, outcomes);
    }

    private SandboxResult nothingCompiled(String executionId, SandboxGradingJobPayload body, String error,
            List<ComponentOutcome> outcomes) {
        return result(executionId, RunnerResult.fromSandbox(error, List.of(), BigDecimal.ZERO,
                suiteOutcomes(body.getSuites()), outcomes), 0);
    }

    private boolean hasElements(List<?> elements) {
        return elements != null && !elements.isEmpty();
    }

    private SandboxResult gradingJobCases(String executionId, SandboxGradingJobPayload body,
            SandboxComponentResults components) {
        Map<String, SuiteVisibility> visibilities = suiteVisibilities(body.getSuites());
        List<CaseResult> cases = new ArrayList<>();
        if (body.getTests() != null) {
            for (SandboxGradingJobPayload.TestPayload test : body.getTests()) {
                cases.add(mapToCase(test.getClassName(), test.getMethodName(), test.getStatus(), test.getSuite(),
                        visibilityOf(visibilities, test.getSuite())));
            }
        }
        boolean hasSuites = hasElements(body.getSuites());
        if (hasSuites) {
            for (SandboxGradingJobPayload.SuitePayload suite : body.getSuites()) {
                suiteCase(suite).ifPresent(cases::add);
            }
        }
        if (!cases.isEmpty()) {
            BigDecimal correctness = correctnessOf(body.getScore());
            if (correctness == null && components != null) {
                correctness = correctnessOf(components.total());
            }
            if (correctness == null) {
                return ungraded(executionId, ENVIRONMENT_FEEDBACK, CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT);
            }
            return result(executionId, RunnerResult.fromSandbox(null, cases, correctness,
                    suiteOutcomes(body.getSuites()), components == null ? List.of() : components.componentOutcomes()), cases.size());
        }
        log.warn("Run {} completed without usable test results: not graded, environment problem ({})",
                executionId, CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT);
        return ungraded(executionId, ENVIRONMENT_FEEDBACK + NO_TEST_RESULTS_DETAIL,
                CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT);
    }

    private BigDecimal correctnessOf(SandboxGradingJobPayload.ScorePayload score) {
        if (score == null || score.getEarned() == null || score.getMax() == null
                || score.getEarned().signum() < 0 || score.getMax().signum() <= 0
                || score.getEarned().compareTo(score.getMax()) > 0) {
            log.warn("Run has no valid weighted score: not graded");
            return null;
        }
        return score.getEarned().multiply(MAX_SCORE).divide(score.getMax(), SCORE_SCALE, RoundingMode.HALF_UP);
    }

    /**
     * The case that stands for a suite that did not report its tests: aborted when it ran out of time or
     * memory, failed when it ended in error. A suite that completed is represented by its tests.
     * @param suite the suite of the answer
     * @return the case, or empty if the suite completed
     */
    private Optional<CaseResult> suiteCase(SandboxGradingJobPayload.SuitePayload suite) {
        String state = suite.getStatus() == null ? "" : suite.getStatus().trim().toUpperCase(Locale.ROOT);
        String caseId = SUITE_CASE_PREFIX + suite.getId();
        if (StatusCode.TIMEOUT.equals(state) || StatusCode.OOM.equals(state)) {
            return Optional.of(CaseResult.builder().caseId(caseId).suite(suite.getId())
                    .visibility(SuiteVisibility.fromAnswered(suite.getVisibility()))
                    .passed(false).timedOut(true).timeUnknown(true)
                    .failureKind(CaseFailureKind.TIMEOUT).build());
        }
        if (TestState.ERROR.equals(state)) {
            return Optional.of(CaseResult.builder().caseId(caseId).suite(suite.getId())
                    .visibility(SuiteVisibility.fromAnswered(suite.getVisibility()))
                    .passed(false).notExecuted(true).failureKind(CaseFailureKind.EXCEPTION).timeUnknown(true).build());
        }
        if (StatusCode.COMPLETED.equals(state)) {
            return Optional.empty();
        }
        throw new InvalidSandboxResultException("The suite has an unknown status: " + suite.getStatus());
    }

    private CaseResult mapTestToCase(SandboxNormalizedResultPayload.TestPayload test) {
        return mapToCase(test.getClassName(), test.getMethodName(), test.getState(), null, SuiteVisibility.TESTS);
    }

    private CaseResult mapToCase(String className, String methodName, String rawState, String suite,
            SuiteVisibility visibility) {
        String caseId = (className != null && !className.isBlank()) ? className + "#" + methodName : methodName;
        String state = rawState == null ? "" : rawState.trim().toUpperCase(Locale.ROOT);
        boolean passed = TestState.PASSED.equals(state);
        CaseFailureKind failureKind = determineFailureKind(state, passed);
        return CaseResult.builder()
                .caseId(caseId)
                .suite(suite)
                .visibility(visibility)
                .passed(passed)
                .notExecuted(!passed && !TestState.FAILED.equals(state) && !TestState.ERROR.equals(state)
                        && !TestState.SKIPPED.equals(state))
                .ignored(TestState.SKIPPED.equals(state))
                .displayName(methodName)
                .failureKind(failureKind)
                .timeUnknown(true)
                .build();
    }

    /**
     * Outcome of every suite the answer reported, so the correction remembers
     * what each one may show and how it ended.
     * @param suites the suites of the answer, may be null
     * @return the outcomes, empty when the answer reported no suite
     */
    private static List<SuiteOutcome> suiteOutcomes(List<SandboxGradingJobPayload.SuitePayload> suites) {
        return suites == null ? List.of() : suites.stream().map(SandboxResultAdapter::suiteOutcome).toList();
    }

    private static SuiteOutcome suiteOutcome(SandboxGradingJobPayload.SuitePayload suite) {
        SandboxGradingJobPayload.ScorePayload score = suite.getScore();
        return new SuiteOutcome(suite.getId(), SuiteVisibility.fromAnswered(suite.getVisibility()), suite.isApproved(),
                score == null ? null : score.getEarned(), score == null ? null : score.getMax(),
                StatusCode.COMPLETED.equalsIgnoreCase(suite.getStatus()), suite.getComponentId());
    }

    private static Map<String, SuiteVisibility> suiteVisibilities(List<SandboxGradingJobPayload.SuitePayload> suites) {
        if (suites == null) {
            return Map.of();
        }
        Map<String, SuiteVisibility> visibilities = new HashMap<>();
        for (SandboxGradingJobPayload.SuitePayload suite : suites) {
            if (suite.getId() != null) {
                visibilities.put(suite.getId(), SuiteVisibility.fromAnswered(suite.getVisibility()));
            }
        }
        return visibilities;
    }

    /**
     * Visibility a case is measured against. A case whose suite is not declared
     * falls back to the contract default.
     * @param visibilities the visibilities the answer declared
     * @param suite the suite of the case, may be null
     * @return the resolved visibility
     */
    private static SuiteVisibility visibilityOf(Map<String, SuiteVisibility> visibilities, String suite) {
        return suite == null ? SuiteVisibility.TESTS : visibilities.getOrDefault(suite, SuiteVisibility.TESTS);
    }

    private CaseFailureKind determineFailureKind(String state, boolean passed) {
        if (passed) {
            return null;
        }
        if (TestState.FAILED.equals(state)) {
            return CaseFailureKind.WRONG_OUTPUT;
        } else if (TestState.ERROR.equals(state)) {
            return CaseFailureKind.EXCEPTION;
        } else if (TestState.SKIPPED.equals(state) || TestState.NOT_RUN.equals(state)) {
            return null;
        }
        log.warn("Unknown test state: {}", state);
        return null;
    }
}
