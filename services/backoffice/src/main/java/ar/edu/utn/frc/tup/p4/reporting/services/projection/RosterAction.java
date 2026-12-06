package ar.edu.utn.frc.tup.p4.reporting.services.projection;

/**
 * Action requested on a course cohort roster by a T02 event.
 */
public enum RosterAction {

    /** Student is active and enrolled in the cohort. */
    ENROLL,

    /** Student withdrew or was removed from the cohort. */
    UNENROLL
}
