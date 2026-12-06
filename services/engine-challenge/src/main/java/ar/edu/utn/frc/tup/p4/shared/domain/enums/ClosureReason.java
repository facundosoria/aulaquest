package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/**
 * Reason why an attempt closed without a correction verdict.
 */
public enum ClosureReason {
    /** Attempt exceeded the correction deadline while awaiting the result. */
    EXPIRED,
    /** Attempt closed exceptionally by a professor or administration. */
    CANCELLED,
    /** Student abandoned the attempt. */
    ABANDONED
}
