package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Lifecycle of a chest configured by a professor (US-12002, DEC-032).
 *
 * <p>Transitions and which fields can change in each state are defined by the
 * management service (Task #12009), not by this enum.</p>
 */
public enum ChestStatus {

    /**
     * Chest being configured. Not visible to students.
     */
    DRAFT,

    /**
     * Chest visible to the students of the course and available for purchase.
     */
    PUBLISHED,

    /**
     * Chest withdrawn by the professor. Not visible to students.
     */
    DEACTIVATED
}
