package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Period of the optional per-student chest purchase limit (DEC-032).
 */
public enum ChestLimitPeriod {

    /**
     * The limit applies per calendar day.
     */
    DAY,

    /**
     * The limit applies per week.
     */
    WEEK,

    /**
     * The limit applies to the whole course cohort.
     */
    COHORT
}
