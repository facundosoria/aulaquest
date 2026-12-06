package ar.edu.utn.frc.tup.p4.enums;

/**
 * Why a correction ended in a status that is not a plain success, stored next
 * to its feedback so the cause can be read later without parsing text.
 */
public enum CorrectionReason {

    /**
     * The student's solution does not compile.
     */
    STUDENT_NO_COMPILE,

    /**
     * The challenge's test suite does not compile: not the student's fault.
     */
    ENVIRONMENT_COMPILE_ERROR,

    /**
     * The student's code ended the JVM before the tests could run.
     */
    STUDENT_JVM_EXIT,

    /**
     * The sandbox ended with an exit code the engine does not know.
     */
    ENVIRONMENT_UNEXPECTED_EXIT,

    /**
     * The sandbox never delivered a result after all the retries.
     */
    RETRY_EXHAUSTED,

    /**
     * The sandbox refused the dispatch: 409 idempotency conflict.
     */
    SANDBOX_IDEMPOTENCY_CONFLICT,

    /**
     * The challenge declares a web stack and the run would be a console.
     */
    WEB_STACK_NOT_DISPATCHABLE,

    /**
     * The bug-fixing baseline the attempt was pinned to can no longer grade it:
     * not the student's fault.
     */
    BUG_FIX_BASELINE_UNAVAILABLE,

    /**
     * The refactoring baseline the attempt was pinned to can no longer grade
     * it: not the student's fault.
     */
    REFACTORING_BASELINE_UNAVAILABLE,

    /**
     * The submitted refactoring solution could not be statically analyzed, so
     * its maintainability cannot be compared: not the student's fault.
     */
    REFACTORING_METRICS_UNAVAILABLE
}
