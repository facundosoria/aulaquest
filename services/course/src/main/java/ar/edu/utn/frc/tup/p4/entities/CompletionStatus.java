package ar.edu.utn.frc.tup.p4.entities;

/**
 * Progress status of a student over an activity.
 */
public enum CompletionStatus {

    /** The student has not completed the activity yet. */
    PENDING,

    /** The student completed the activity. */
    COMPLETED,

    /** The student failed the activity. */
    FAILED
}
