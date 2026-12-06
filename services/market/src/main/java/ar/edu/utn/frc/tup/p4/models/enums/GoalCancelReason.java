package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Reason why a collective goal was cancelled (US-9479 T02 / Task-9560).
 */
public enum GoalCancelReason {

    /**
     * The goal was cancelled directly by the professor.
     */
    PROFESSOR,

    /**
     * The goal was cancelled because the course cohort was archived.
     */
    COURSE_ARCHIVED
}
