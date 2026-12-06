package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Enumeration of attempt consumption rules for boosts in PER_EXAM mode.
 */
public enum ConsumptionRule {

    /**
     * Deducts an attempt regardless of pass or fail result.
     */
    ALWAYS_CONSUME,

    /**
     * Deducts an attempt strictly when the student passes the evaluation.
     */
    CONSUME_ON_PASS_ONLY
}
