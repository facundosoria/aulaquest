package ar.edu.utn.frc.tup.p4.entities;

/**
 * What makes a day count for the daily streak of a cohort.
 */
public enum StreakDayRule {
    /** The day counts with one passed challenge. */
    ANY_PASSED,
    /** The day counts when the daily goal was reached. */
    DAILY_GOAL
}
