package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

/** Next bounded action of an inference, decided by Practical and persisted durably. */
@SuppressWarnings("PMD.CommentSize")
public enum GradingRecoveryAction {

    /** No action is scheduled. */
    NONE,

    /** The adapter confirmed no dispatch: the same identity may be claimed again after eligibility checks. */
    RETRY_DISPATCH,

    /** Execution or spending may have happened: reconcile the same operation, never re-dispatch. */
    RECONCILE,

    /** Notify the teacher once the attempt has been without a correction long enough. */
    NOTIFY_TEACHER
}
