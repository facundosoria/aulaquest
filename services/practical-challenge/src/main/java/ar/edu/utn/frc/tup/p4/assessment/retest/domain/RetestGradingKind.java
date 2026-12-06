package ar.edu.utn.frc.tup.p4.assessment.retest.domain;

/**
 * Who owns the grade of an attempt, which decides how the grade of its retest is computed. The values are
 * stored as written, so they are part of the contract.
 */
@SuppressWarnings("PMD.CommentSize")
public enum RetestGradingKind {

    /** The internal engine: the grade is the quality of the run. */
    ENGINE,

    /** A global grading plan: the grade is the weighted sum of its criteria. */
    PLAN,

    /** An attempt that has no grade: the retest gives it the first one, through the ordinary pipeline. */
    FIRST
}
