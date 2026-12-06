package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Policy defining what happens to pledged coins if a collective goal fails to
 * reach its target amount before closing (D5).
 *
 * <p>{@link #REFUND} is the canonical default policy across the domain
 * (D5, D18).</p>
 */
public enum GoalFailurePolicy {

    /**
     * Default policy: all pledged coin holds are released and returned to
     * contributors without loss (D5, D18).
     */
    REFUND,

    /**
     * Forfeiture policy: pledged coin holds are debited and forfeited if the
     * goal fails to reach the target amount by its closing deadline (D5, D18).
     */
    FORFEIT;

    /**
     * Canonical default failure policy applied when creating collective
     * goals (D5).
     */
    public static final GoalFailurePolicy DEFAULT = REFUND;
}
