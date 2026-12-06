package ar.edu.utn.frc.tup.p4.engine.runner;

import com.fasterxml.jackson.annotation.JsonInclude;

import lombok.AccessLevel;
import lombok.Builder;
import lombok.Value;

import java.util.List;
import java.util.Optional;
import java.math.BigDecimal;

/**
 * Raw response of one runner call: what happened when the solution and
 * the tests were dispatched to the sandbox. The engine turns this into
 * dimension scores; it never returns this shape to the student
 * directly.
 */
@Value
@Builder(access = AccessLevel.PRIVATE)
@SuppressWarnings("PMD.CommentSize")
public class RunnerResult {

    /**
     * The compiler's error output, or {@code null} if the solution
     * compiled.
     */
    private final String compilationError;

    /**
     * Outcome of every case that was run. Empty when the solution did
     * not compile.
     */
    private final List<CaseResult> cases;

    /**
     * Aggregate metrics derived from {@code cases}.
     */
    private final RunnerMetrics metrics;

    /** Weighted correctness supplied by the grading engine, or null for local runs. */
    private final BigDecimal correctnessScore;

    /** Whether per-case timing is calibrated for performance grading. */
    private final boolean performanceApplicable;

    /**
     * Outcome of every suite the answer reported, or empty when it reported
     * none: a local run, or a legacy shape of the answer.
     */
    private final List<SuiteOutcome> suites;

    /**
     * Result of every selected component of a multi-component run, or empty for any other run, which
     * then serializes exactly as it did before this field existed.
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private final List<ComponentOutcome> components;

    /**
     * Builds a result from the runner's raw output, deriving the
     * aggregate metrics from the per-case results.
     * @param failure the compiler's error output, or {@code null} if
     *        the solution compiled
     * @param caseResults the outcome of every case that was run
     * @return the resulting runner outcome
     */
    public static RunnerResult of(String failure, List<CaseResult> caseResults) {
        List<CaseResult> safeCases = caseResults == null ? List.of() : List.copyOf(caseResults);
        return RunnerResult.builder()
                .compilationError(failure)
                .cases(safeCases)
                .metrics(RunnerMetrics.from(safeCases))
                .performanceApplicable(true)
                .suites(List.of())
                .components(List.of())
                .build();
    }

    /**
     * Builds a remote result without inventing test durations from suite timeouts.
     * @param failure compilation error, or null
     * @param caseResults reported test outcomes
     * @param score validated weighted correctness, or null for an aborted run
     * @return remote outcome with performance disabled until timing is calibrated
     */
    public static RunnerResult fromSandbox(String failure, List<CaseResult> caseResults, BigDecimal score) {
        return fromSandbox(failure, caseResults, score, List.of());
    }

    /**
     * Builds a remote result that also remembers the outcome of every suite.
     * @param failure compilation error, or null
     * @param caseResults reported test outcomes
     * @param score validated weighted correctness, or null for an aborted run
     * @param suites the outcome of every suite the answer reported
     * @return remote outcome with performance disabled until timing is calibrated
     */
    public static RunnerResult fromSandbox(String failure, List<CaseResult> caseResults, BigDecimal score,
            List<SuiteOutcome> suites) {
        return fromSandbox(failure, caseResults, score, suites, List.of());
    }

    /**
     * Builds a remote result of a multi-component run.
     * @param failure compilation error, or null
     * @param caseResults reported test outcomes
     * @param score validated weighted correctness, or null for an aborted run
     * @param suites the outcome of every suite the answer reported
     * @param components the result of every selected component
     * @return remote outcome with performance disabled until timing is calibrated
     */
    public static RunnerResult fromSandbox(String failure, List<CaseResult> caseResults, BigDecimal score,
            List<SuiteOutcome> suites, List<ComponentOutcome> components) {
        List<CaseResult> safeCases = List.copyOf(caseResults);
        return RunnerResult.builder().compilationError(failure).cases(safeCases)
                .metrics(RunnerMetrics.from(safeCases)).correctnessScore(score).performanceApplicable(false)
                .suites(suites == null ? List.of() : List.copyOf(suites))
                .components(components == null ? List.of() : List.copyOf(components)).build();
    }

    /**
     * Attaches suite completion evidence without changing the grading metrics.
     * @param outcomes reported suites
     * @return immutable result with the suite evidence
     */
    public RunnerResult withSuites(List<SuiteOutcome> outcomes) {
        return RunnerResult.builder().compilationError(compilationError).cases(cases).metrics(metrics)
                .correctnessScore(correctnessScore).performanceApplicable(performanceApplicable)
                .suites(List.copyOf(outcomes)).components(components).build();
    }

    /**
     * Whether the solution failed to compile.
     * @return {@code true} if there is a compiler error
     */
    public boolean hasCompilationError() {
        return compilationError != null && !compilationError.isBlank();
    }

    /**
     * Names the selected components whose code did not compile. A multi-component run keeps grading the
     * components that compiled and leaves {@link #compilationError} empty, so this is the only trace of the
     * ones that did not. A component without hidden tests did not fail to compile and is not named.
     * @return {@code component web} or {@code components api, web}, empty when every component compiled
     *         or the run is not multi-component
     */
    public Optional<String> uncompiledComponents() {
        List<String> ids = components == null ? List.of() : components.stream()
                .filter(component -> ComponentOutcome.COMPILATION_FAILED.equals(component.compilationStatus()))
                .map(ComponentOutcome::componentId).toList();
        if (ids.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of((ids.size() == 1 ? "component " : "components ") + String.join(", ", ids));
    }

    /**
     * How many cases passed.
     * @return the count of passed cases
     */
    public long passedCount() {
        return cases.stream().filter(CaseResult::isPassed).count();
    }

    /**
     * How many cases were run in total.
     * @return the total case count
     */
    public int totalCount() {
        return cases.size();
    }
}
