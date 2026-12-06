package ar.edu.utn.frc.tup.p4.bugfix.domain;

import java.util.List;

/**
 * Reads a draft run by the tests that matter: only a failing private test is
 * evidence that the seeded bug is detected, so a failing visible test alone
 * never makes a draft ready.
 */
public final class DraftPreviewVerdict {

    /** Reason of a run where only visible tests fail. */
    public static final String ONLY_VISIBLE_FAIL = "Only visible tests fail, so no private test detects the bug";

    /** Reason of a run in which no private test executed. */
    public static final String NO_PRIVATE_TEST = "No private test ran; add at least one private test";

    private DraftPreviewVerdict() {
    }

    /**
     * Re-reads an outcome of a draft run.
     * @param outcome the outcome over every executed test
     * @param privateClasses fully qualified names of the private test classes
     * @return the same outcome, or the one the private tests justify
     */
    public static BaselineOutcome apply(BaselineOutcome outcome, List<String> privateClasses) {
        if (outcome.status() == BaselineStatus.FAILED) {
            return outcome;
        }
        boolean privateFailing = outcome.failingTests().stream()
                .anyMatch(test -> DraftSnapshot.isPrivateCase(test, privateClasses));
        boolean privatePassing = outcome.passingTests().stream()
                .anyMatch(test -> DraftSnapshot.isPrivateCase(test, privateClasses));
        if (!privateFailing && !privatePassing) {
            return BaselineOutcome.failed(NO_PRIVATE_TEST);
        }
        if (privateFailing) {
            return new BaselineOutcome(BaselineStatus.READY, outcome.failingTests(), outcome.passingTests(), null);
        }
        String reason = outcome.failingTests().isEmpty() ? BaselineOutcome.NO_FAILING_TEST : ONLY_VISIBLE_FAIL;
        return new BaselineOutcome(BaselineStatus.INVALID, outcome.failingTests(), outcome.passingTests(), reason);
    }
}
