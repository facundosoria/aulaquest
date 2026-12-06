package ar.edu.utn.frc.tup.p4.assessment.retest.domain;

/**
 * Why an attempt was not run, did not finish or was not applied. The values are stored as written, so they
 * are part of the contract.
 */
@SuppressWarnings("PMD.CommentSize")
public enum RetestReasonCode {

    /** The professor already set a grade by hand; a retest never overrides it. */
    ADJUSTED_BY_PROFESSOR,

    /** The attempt has no graded correction announced to the Motor, so there is no grade to revise. */
    NOT_GRADED,

    /** The grade is owned by a global plan or by the AI evaluator, which this phase does not retest. */
    UNSUPPORTED_GRADING,

    /** The baseline that grades the new tests is not ready for what the attempt started from. */
    BASELINE_NOT_READY,

    /** The attempt has a correction in progress, which the ordinary pipeline will finish. */
    STILL_EVALUATING,

    /** The attempt is not a repository attempt, so there are no files to run. */
    NOT_A_REPOSITORY_ATTEMPT,

    /** The runner could not be started for the attempt. */
    DISPATCH_FAILED,

    /**
     * The challenge uses a web stack and its component stacks cannot travel, so the attempt is never run as a
     * console. It is not a transient failure: wait for the web chain (publication and dispatch flag).
     */
    WEB_STACK_NOT_DISPATCHABLE,

    /** The run ended without a usable grade. */
    RUN_FAILED,

    /** The course of the attempt is closed, so its grade cannot change. */
    COURSE_CLOSED,

    /** The grade of the attempt changed after the batch was asked. */
    GRADE_CHANGED,

    /**
     * The attempt failed a required minimum of its global plan. Only a professor can waive that, so a retest never
     * revises the grade of such an attempt.
     */
    MINIMUMS_NOT_MET,

    /**
     * The AI criteria had to be scored again and the run could not finish without a professor: no budget left,
     * the AI permission is off, or the input is not available.
     */
    AI_UNAVAILABLE,

    /** The grade adjustment refused the change. */
    ADJUSTMENT_REFUSED
}
