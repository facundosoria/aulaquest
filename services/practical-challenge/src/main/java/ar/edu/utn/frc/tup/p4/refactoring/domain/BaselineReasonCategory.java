package ar.edu.utn.frc.tup.p4.refactoring.domain;

/**
 * Stable category of a terminal refactoring baseline reason. The stored reason is
 * backend-owned text; this category is the additive, client-facing discriminator.
 */
public enum BaselineReasonCategory {

    /** The suite skipped, ignored or omitted tests. */
    OMITTED_TESTS,

    /** The starter does not pass its hidden regression tests. */
    TESTS_FAILED,

    /** The starter or its tests do not compile. */
    COMPILATION_FAILED,

    /** The run was cut short by time or memory. */
    TIMEOUT,

    /** The sandbox failed, refused or could not start or grade the run. */
    SANDBOX_FAILURE,

    /** The analyzer could not compute the starter metrics. */
    METRICS_UNAVAILABLE,

    /** The challenge has no hidden regression suite to run. */
    MISSING_TESTS,

    /** The hidden policy manifest is missing or invalid. */
    INVALID_POLICY,

    /** The template is incomplete or cannot be read. */
    INVALID_TEMPLATE,

    /** A terminal reason that no category recognizes, including legacy rows. */
    OTHER;

    /**
     * Derives the category of a terminal run. A ready or pending run has none.
     * @param status the run status
     * @param reason the stored reason, may be null
     * @return the category, or null when the run is not terminal
     */
    @SuppressWarnings("PMD.CognitiveComplexity")
    public static BaselineReasonCategory from(BaselineStatus status, String reason) {
        if (status != BaselineStatus.INVALID && status != BaselineStatus.FAILED) {
            return null;
        }
        if (reason == null || reason.isBlank()) {
            return OTHER;
        }
        if (BaselineOutcome.OMITTED_TESTS.equals(reason)) {
            return OMITTED_TESTS;
        }
        if (BaselineOutcome.STARTER_FAILS.equals(reason)) {
            return TESTS_FAILED;
        }
        if (reason.startsWith(BaselineOutcome.COMPILATION_PREFIX)) {
            return COMPILATION_FAILED;
        }
        if (BaselineOutcome.INCOMPLETE_RUN.equals(reason) || BaselineOutcome.CUT_SHORT.equals(reason)
                || reason.startsWith("The starter ran out of time")) {
            return TIMEOUT;
        }
        if (BaselineOutcome.NO_METRICS.equals(reason) || reason.startsWith("The refactoring analyzer")) {
            return METRICS_UNAVAILABLE;
        }
        if (BaselineOutcome.NO_TEST.equals(reason) || BaselineOutcome.NO_TESTS.equals(reason)
                || reason.startsWith("The challenge has no hidden")) {
            return MISSING_TESTS;
        }
        if (BaselineOutcome.NO_POLICY.equals(reason) || reason.startsWith("The refactoring policy manifest")) {
            return INVALID_POLICY;
        }
        if (BaselineOutcome.BAD_REPOSITORY.equals(reason) || reason.startsWith("The template is incomplete")
                || reason.startsWith("The template could not be read")) {
            return INVALID_TEMPLATE;
        }
        if (BaselineOutcome.NO_TOOLCHAIN.equals(reason) || reason.contains("sandbox") || reason.startsWith("No runner")
                || reason.startsWith("No toolchain") || reason.startsWith("The run of the starter")
                || reason.startsWith("The starter could not be run")
                || reason.startsWith("The starter baseline could not be requested")) {
            return SANDBOX_FAILURE;
        }
        return OTHER;
    }
}
