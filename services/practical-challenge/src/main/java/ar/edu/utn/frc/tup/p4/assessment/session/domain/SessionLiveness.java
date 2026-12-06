package ar.edu.utn.frc.tup.p4.assessment.session.domain;

/**
 * Liveness flag of an active session (SES-008). Going offline never revokes the
 * session nor applies any penalty.
 */
public enum SessionLiveness {

    /** Heartbeats arrive inside the offline threshold. */
    ONLINE,

    /** No heartbeat arrived for the offline threshold. */
    OFFLINE
}
