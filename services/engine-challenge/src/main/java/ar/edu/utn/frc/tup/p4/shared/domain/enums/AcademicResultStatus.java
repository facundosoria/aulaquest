package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/**
 * Defines the normalized academic outcome of an attempt.
 */
public enum AcademicResultStatus {
    /** The score reached or exceeded the approval threshold. */
    PASSED,
    /** The score did not reach the approval threshold. */
    FAILED,
    /** The result has not been calculated yet. */
    PENDING
}
