package ar.edu.utn.frc.tup.p4.assessment.session.domain;

/**
 * Permission of a session token (CON-300). Each container-facing route requires
 * one of them. A new session gets all of them; an older one keeps its own.
 */
public enum SessionScope {

    /** Send activity batches. */
    INGEST,

    /** Reach the Git proxy. */
    GIT,

    /** Reach the AI route. */
    AI,

    /** Submit the attempt (CON-208); honoured during the flush grace. */
    SUBMIT
}
