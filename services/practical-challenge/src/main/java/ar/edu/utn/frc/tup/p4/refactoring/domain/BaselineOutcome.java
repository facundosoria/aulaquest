package ar.edu.utn.frc.tup.p4.refactoring.domain;

import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;

import java.util.List;

/**
 * How a run of the hidden regression suite against the starter ended.
 *
 * @param status the resulting state
 * @param failingTests ids of the failed tests, sorted
 * @param passingTests ids of the passed tests, sorted
 * @param metrics computed metrics, null unless the starter passed
 * @param reason why the run is not usable, or {@code null} when it is
 */
@SuppressWarnings("PMD.CommentSize")
public record BaselineOutcome(BaselineStatus status, List<String> failingTests, List<String> passingTests,
        RefactoringMetrics metrics, String reason) {

    /** Reason of a run that reported no test at all. */
    public static final String NO_TEST = "The starter suite reported no test";

    /** Reason of a run with omitted or ignored cases: an authoring problem, not an execution one. */
    public static final String OMITTED_TESTS = "The hidden regression suite must not skip, ignore or omit tests";

    /** Reason of a run the sandbox cut short before it finished. */
    public static final String INCOMPLETE_RUN = "The starter suite was cut short before it finished";

    /** Reason of a starter that does not pass its own regression suite. */
    public static final String STARTER_FAILS = "The starter does not pass every hidden regression test";

    /** Reason of a starter without deterministic metrics. */
    public static final String NO_METRICS = "The refactoring analyzer could not compute the starter metrics";

    /** Prefix of a compilation failure. */
    public static final String COMPILATION_PREFIX = "The starter or its tests do not compile: ";

    /** Reason of a template without the hidden regression suite. */
    public static final String NO_TESTS = "The challenge has no hidden regression tests to run";

    /** Reason of a template whose policy manifest cannot be read. */
    public static final String NO_POLICY = "The refactoring policy manifest is missing or invalid";

    /** Reason of a run the sandbox cut short. */
    public static final String CUT_SHORT = "The starter ran out of time or memory before the tests ended";

    /** Reason of a language no toolchain serves. */
    public static final String NO_TOOLCHAIN = "No toolchain runs the language of the challenge";

    /** Reason of a template repository that is not a valid reference. */
    public static final String BAD_REPOSITORY = "The template repository of the challenge is not a valid reference";

    /**
     * Copies the lists so the outcome stays immutable.
     */
    public BaselineOutcome {
        failingTests = List.copyOf(failingTests);
        passingTests = List.copyOf(passingTests);
    }

    /**
     * Reads a starter run. {@code READY} requires every executable case to pass
     * and the metrics to be present.
     * @param result the graded answer of the run
     * @param metrics the computed metrics, may be null when analysis failed
     * @return the outcome
     */
    public static BaselineOutcome of(RunnerResult result, RefactoringMetrics metrics) {
        if (result.getCompilationError() != null) {
            return failed(COMPILATION_PREFIX + result.getCompilationError());
        }
        // A component of the starter that does not compile would leave its tests out of the baseline.
        var uncompiled = result.uncompiledComponents();
        if (uncompiled.isPresent()) {
            return failed(COMPILATION_PREFIX + uncompiled.get());
        }
        List<CaseResult> cases = result.getCases() == null ? List.of() : result.getCases();
        if (cases.isEmpty()) {
            return new BaselineOutcome(BaselineStatus.INVALID, List.of(), List.of(), null, NO_TEST);
        }
        if (cases.stream().anyMatch(test -> test.isIgnored() || test.isNotExecuted())) {
            return new BaselineOutcome(BaselineStatus.INVALID, List.of(), List.of(), null, OMITTED_TESTS);
        }
        if (cases.stream().anyMatch(CaseResult::isTimedOut)
                || result.getSuites() != null && result.getSuites().stream().anyMatch(suite -> !suite.completed())) {
            return failed(INCOMPLETE_RUN);
        }
        List<String> failing = cases.stream().filter(test -> !test.isPassed()).map(CaseResult::getCaseId)
                .distinct().sorted().toList();
        List<String> passing = cases.stream().filter(CaseResult::isPassed).map(CaseResult::getCaseId)
                .distinct().sorted().toList();
        if (!failing.isEmpty()) {
            return new BaselineOutcome(BaselineStatus.INVALID, failing, passing, null, STARTER_FAILS);
        }
        if (metrics == null) {
            return new BaselineOutcome(BaselineStatus.INVALID, failing, passing, null, NO_METRICS);
        }
        return new BaselineOutcome(BaselineStatus.READY, failing, passing, metrics, null);
    }

    /**
     * An outcome for a run that could not be used.
     * @param reason why
     * @return the {@code FAILED} outcome
     */
    public static BaselineOutcome failed(String reason) {
        return new BaselineOutcome(BaselineStatus.FAILED, List.of(), List.of(), null, reason);
    }

    /**
     * An outcome that is invalid because the submission or starter is not usable.
     * @param reason why
     * @return the {@code INVALID} outcome
     */
    public static BaselineOutcome invalid(String reason) {
        return new BaselineOutcome(BaselineStatus.INVALID, List.of(), List.of(), null, reason);
    }
}
