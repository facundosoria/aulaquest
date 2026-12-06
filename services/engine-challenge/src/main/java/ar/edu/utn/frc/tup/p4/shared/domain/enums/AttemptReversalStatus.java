package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/**
 * Outcome of a professor-requested reversal of an already settled attempt.
 */
public enum AttemptReversalStatus {
    /** The reversal event was published; no Accounting answer arrived yet. */
    PENDING,
    /** Accounting applied the reversal (LIQUIDATION_REVERSED). */
    APPLIED,
    /** Accounting declined the reversal (LIQUIDATION_REVERSAL_REJECTED). */
    REJECTED
}
