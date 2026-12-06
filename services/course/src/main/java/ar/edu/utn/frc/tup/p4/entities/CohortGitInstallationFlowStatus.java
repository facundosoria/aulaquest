package ar.edu.utn.frc.tup.p4.entities;

/**
 * Lifecycle status of a cohort GitHub App installation flow.
 */
public enum CohortGitInstallationFlowStatus {

    /** Flow was issued and can still be consumed or cancelled. */
    PENDING,

    /** Flow was consumed exactly once by a successful installation callback. */
    CONSUMED,

    /** Flow was cancelled by its actor before being consumed. */
    CANCELLED
}
