package ar.edu.utn.frc.tup.p4.assessment.adjustment.domain;

/**
 * Discriminator of an entry inside a criterion-based grade adjustment snapshot.
 */
public enum GradeAdjustmentKind {

    /** A rubric or grading-plan criterion. */
    CRITERION,

    /** A correction-engine dimension (such as CORRECTNESS or STYLE). */
    DIMENSION
}
