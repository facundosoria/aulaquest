package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/**
 * Confirmation status of an economic effect block (lives, coins, items).
 */
public enum EconomicBlockStatus {
    /** Accounting confirmed the effect for the attempt. */
    CONFIRMED,
    /** Accounting has not yet settled or confirmed this block for the current revision. */
    PENDING,
    /** Effect cannot be established from the available Accounting data. */
    UNKNOWN
}
