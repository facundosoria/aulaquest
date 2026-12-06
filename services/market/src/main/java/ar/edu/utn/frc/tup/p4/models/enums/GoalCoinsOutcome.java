package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Outcome applied to contributed coins when a collective goal fails
 * or is cancelled (US-9479 T02 / Task-9560).
 */
public enum GoalCoinsOutcome {

    /**
     * Pledged coin holds are released and returned to contributors.
     */
    REFUNDED,

    /**
     * Pledged coin holds are debited and forfeited.
     */
    FORFEITED
}
