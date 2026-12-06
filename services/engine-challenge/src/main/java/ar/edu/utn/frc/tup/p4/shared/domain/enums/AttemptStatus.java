package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/**
 * Defines the lifecycle states planned for a student attempt.
 */
public enum AttemptStatus {
    /** Motor is provisioning the practical workspace before the timer starts. */
    PROVISIONING,
    /** The attempt is open and its timer is running. */
    STARTED,
    /** The student submitted an answer. */
    SUBMITTED,
    /** The attempt is being corrected. */
    EVALUATING,
    /** The attempt closed with a verdict. */
    COMPLETED,
    /** The attempt is awaiting a manual grade from the professor (G09-HU40). */
    PENDING_MANUAL,
    /** The attempt closed without a verdict because it expired, was cancelled,
     * or was abandoned. */
    FAILED
}
