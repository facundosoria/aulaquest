package ar.edu.utn.frc.tup.p4.entities;

/**
 * Validation status of a student Enrollment.
 */
public enum EnrollmentStatus {

    /** Enrollment awaits a professor decision. */
    PENDING,

    /** Enrollment is confirmed and the student may attend the cohort. */
    VALIDATED,

    /** Enrollment was rejected by a professor. */
    REJECTED
}
