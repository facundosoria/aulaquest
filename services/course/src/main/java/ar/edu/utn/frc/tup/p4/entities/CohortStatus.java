package ar.edu.utn.frc.tup.p4.entities;

/**
 * Lifecycle status of a Course Cohort.
 */
public enum CohortStatus {

    /** Cohort is in draft mode and not yet published. */
    DRAFT,

    /** Cohort is currently open or running. */
    ACTIVE,

    /** Cohort has concluded. */
    ARCHIVED
}
