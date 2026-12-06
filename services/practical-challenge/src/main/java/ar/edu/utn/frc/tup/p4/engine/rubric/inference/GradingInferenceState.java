package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

/** Durable inference state, deliberately separate from correction publication and grading eligibility. */
@SuppressWarnings("PMD.CommentSize")
public enum GradingInferenceState {
    /** Complete immutable input committed before dispatch. */
    PREPARED,
    /** A fenced dispatch claim is committed; execution may happen outside the transaction. */
    DISPATCHING,
    /** Adapter confirmed no dispatch; the same identity may be claimed again after eligibility checks. */
    NOT_DISPATCHED,
    /** Execution or spending is uncertain; never automatically claim again. */
    UNKNOWN,
    /** Correlated, arithmetically valid output retained privately, not approved for publication. */
    COMPLETED,
    /** Correlated callback was invalid; no automatic regeneration or student zero. */
    REJECTED,
    /** Automatic work stopped; a late correlated receipt may still be retained for audit. */
    CANCELLED
}
