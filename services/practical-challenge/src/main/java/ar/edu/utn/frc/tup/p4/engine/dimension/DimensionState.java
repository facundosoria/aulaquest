package ar.edu.utn.frc.tup.p4.engine.dimension;

/**
 * Lifecycle state of a single dimension's score, independent of the
 * overall {@link ar.edu.utn.frc.tup.p4.engine.EngineResultStatus}. A
 * sandbox that is down is not the same as code that is bad, which is
 * not the same as a dimension that simply does not apply.
 */
@SuppressWarnings("PMD.CommentSize")
public enum DimensionState {

    /**
     * The dimension was scored; {@code subScore} is final.
     */
    COMPLETED,

    /**
     * The dimension needs the sandbox and it did not answer yet. It is
     * transient: a retry once the sandbox is back can resolve it.
     */
    PENDING_SANDBOX,

    /**
     * There is no analyzer for the solution's language, so this
     * dimension cannot be scored. It is final: retrying will not
     * change it.
     */
    NOT_APPLICABLE,

    /**
     * The dimension could not be fully scored yet: a criterion of the criteria block failed or needs
     * a teacher, and the rubric asks to hold the quality until it is resolved. It is not zero, and no
     * weight is redistributed. A new evaluation, or the decision of a teacher, resolves it.
     */
    PENDING_REVIEW,

    /**
     * The dimension needed the sandbox, but the correction was closed without
     * grading it (an environment failure, or the run never delivered). It is
     * final and only stored: the aggregation never produces it. Unlike
     * {@link #PENDING_SANDBOX} nobody is waiting for it any more.
     */
    NOT_GRADED
}
