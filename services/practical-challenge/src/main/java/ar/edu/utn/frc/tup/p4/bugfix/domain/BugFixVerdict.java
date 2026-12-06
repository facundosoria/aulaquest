package ar.edu.utn.frc.tup.p4.bugfix.domain;

import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

// Reading of a student's run of a bug-fixing challenge against the run of the
// same tests on the original code: the student passes when every test that
// failed with the original code passes now. Both id lists are sorted.
/**
 * A student's run compared with the run on the original code.
 * @param required how many tests failed with the original code
 * @param fixed how many of them pass now
 * @param stillFailing tests that failed with the original code and still fail
 * @param regressions tests that passed with the original code and fail now
 */
@SuppressWarnings("PMD.CommentSize")
public record BugFixVerdict(int required, int fixed, List<String> stillFailing, List<String> regressions) {

    /**
     * Copies the lists so the verdict stays immutable.
     */
    public BugFixVerdict {
        stillFailing = List.copyOf(stillFailing);
        regressions = List.copyOf(regressions);
    }

    // A test the student's run does not report, or a run that did not compile,
    // counts as not passing.
    /**
     * Compares a student's run with the run on the original code.
     * @param failingWithOriginal tests that failed with the original code
     * @param passingWithOriginal tests that passed with the original code
     * @param studentRun the student's run
     * @return the verdict
     */
    public static BugFixVerdict of(Collection<String> failingWithOriginal, Collection<String> passingWithOriginal,
            RunnerResult studentRun) {
        return compare(failingWithOriginal, passingWithOriginal, passingIds(studentRun));
    }

    /**
     * Compares a student's run with the run on the original code counting as passing only a test that really ran:
     * a skipped or not executed case is never evidence that the behavior was preserved.
     * @param failingWithOriginal tests that failed with the original code
     * @param passingWithOriginal tests that passed with the original code
     * @param studentRun the student's run
     * @return the verdict
     */
    public static BugFixVerdict ofExecutedTests(Collection<String> failingWithOriginal,
            Collection<String> passingWithOriginal, RunnerResult studentRun) {
        return compare(failingWithOriginal, passingWithOriginal, executedPassingIds(studentRun));
    }

    private static BugFixVerdict compare(Collection<String> failingWithOriginal,
            Collection<String> passingWithOriginal, Set<String> passingNow) {
        List<String> stillFailing = failingWithOriginal.stream().filter(id -> !passingNow.contains(id))
                .distinct().sorted().toList();
        List<String> regressions = passingWithOriginal.stream().filter(id -> !passingNow.contains(id))
                .distinct().sorted().toList();
        int required = (int) failingWithOriginal.stream().distinct().count();
        return new BugFixVerdict(required, required - stillFailing.size(), stillFailing, regressions);
    }

    /**
     * Whether the student passes: every test that failed with the original code
     * passes now.
     * @return true when nothing is left to fix
     */
    public boolean met() {
        return required > 0 && stillFailing.isEmpty();
    }

    /**
     * Whether the student passes under the no-regression rule: every test that failed with the original code passes
     * now and no test that passed with the original code fails or disappears.
     * @return true when nothing is left to fix and nothing was broken
     */
    public boolean metWithoutRegressions() {
        return met() && regressions.isEmpty();
    }

    private static Set<String> executedPassingIds(RunnerResult run) {
        if (run == null || run.getCompilationError() != null || run.getCases() == null) {
            return Set.of();
        }
        return run.getCases().stream().filter(CaseResult::isPassed)
                .filter(result -> !result.isIgnored() && !result.isNotExecuted())
                .map(CaseResult::getCaseId).collect(Collectors.toSet());
    }

    private static Set<String> passingIds(RunnerResult run) {
        if (run == null || run.getCompilationError() != null || run.getCases() == null) {
            return Set.of();
        }
        return run.getCases().stream().filter(CaseResult::isPassed).map(CaseResult::getCaseId)
                .collect(Collectors.toSet());
    }
}
