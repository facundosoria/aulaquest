package ar.edu.utn.frc.tup.p4.bugfix.application;

/** State of a professor's run against the current editor draft. */
public enum BugFixPreviewStatus {
    /** Waiting for runner evidence. */
    PENDING,
    /** Executed tests detect the planted bug. */
    READY,
    /** Every executed test passes. */
    INVALID,
    /** Execution evidence is missing or unusable. */
    FAILED
}
