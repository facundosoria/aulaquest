package ar.edu.utn.frc.tup.p4.bugfix.domain;

import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;

import java.util.List;

// What the run of the hidden tests against the original code says: which
// tests the bug makes fail and which ones already pass.
/**
 * How a run of the hidden tests against the original code ended.
 * @param status the resulting state
 * @param failingTests ids of the tests that failed, sorted
 * @param passingTests ids of the tests that passed, sorted
 * @param reason why the run is not usable, or {@code null} when it is
 */
public record BaselineOutcome(BaselineStatus status, List<String> failingTests, List<String> passingTests,
        String reason) {

    /**
     * Reason of a run in which every test passed.
     */
    public static final String NO_FAILING_TEST = "Every test passes with the original code, so none of them"
            + " detects the bug";

    /**
     * Reason of a run that reported no test at all.
     */
    public static final String NO_TEST = "The run reported no test";

    /** Reason of a run containing omitted tests or an unfinished suite. */
    public static final String INCOMPLETE_RUN = "The test run was incomplete";

    /**
     * Prefix of the reason of a run that did not compile.
     */
    public static final String COMPILATION_PREFIX = "The original code or its tests do not compile: ";

    /**
     * Copies the lists so the outcome stays immutable.
     */
    public BaselineOutcome {
        failingTests = List.copyOf(failingTests);
        passingTests = List.copyOf(passingTests);
    }

    /**
     * Reads the run of the tests against the original code.
     * @param result the graded answer of the run
     * @return {@code READY} when some test fails, {@code INVALID} when none does,
     *         {@code FAILED} when nothing ran or a selected component does not compile
     */
    public static BaselineOutcome of(RunnerResult result) {
        if (result.getCompilationError() != null) {
            return failed(COMPILATION_PREFIX + result.getCompilationError());
        }
        // The original code is the teacher's draft: a component that does not
        // compile would drop its tests from the baseline and its points out of
        // reach instead of being reported.
        var uncompiled = result.uncompiledComponents();
        if (uncompiled.isPresent()) {
            return failed(COMPILATION_PREFIX + uncompiled.get());
        }
        List<CaseResult> cases = result.getCases() == null ? List.of() : result.getCases();
        if (cases.isEmpty()) {
            return failed(NO_TEST);
        }
        if (cases.stream().anyMatch(test -> test.isTimedOut() || test.isNotExecuted())
                || result.getSuites().stream().anyMatch(suite -> !suite.completed())) {
            return failed(INCOMPLETE_RUN);
        }
        List<String> failing = idsOf(cases, false);
        List<String> passing = idsOf(cases, true);
        if (failing.isEmpty()) {
            return new BaselineOutcome(BaselineStatus.INVALID, failing, passing, NO_FAILING_TEST);
        }
        return new BaselineOutcome(BaselineStatus.READY, failing, passing, null);
    }

    /**
     * An outcome for a run that could not be used.
     * @param reason why
     * @return the {@code FAILED} outcome
     */
    public static BaselineOutcome failed(String reason) {
        return new BaselineOutcome(BaselineStatus.FAILED, List.of(), List.of(), reason);
    }

    private static List<String> idsOf(List<CaseResult> cases, boolean passed) {
        return cases.stream().filter(testCase -> !testCase.isIgnored() && testCase.isPassed() == passed)
                .map(CaseResult::getCaseId)
                .distinct().sorted().toList();
    }
}
