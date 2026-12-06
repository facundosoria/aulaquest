package ar.edu.utn.frc.tup.p4.reporting.entities;

/**
 * Who receives a manual alert (#11865).
 */
public enum ManualAlertRecipients {
    /** Every student enrolled in the course roster. */
    ALL_COURSE,

    /** Only the students the author picked, all of them enrolled in the course. */
    SELECTED
}
