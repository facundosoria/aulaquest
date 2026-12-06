package ar.edu.utn.frc.tup.p4.assessment.session.domain;

/**
 * State of an assessment session (CON-301). A terminal state never returns to
 * {@link #ACTIVE}. Whether the app is online is a liveness flag of an active
 * session, not a state.
 */
public enum SessionState {

    /** The session may operate. */
    ACTIVE,

    /** Closed by a logout, an administrator or a newer session. */
    REVOKED,

    /** Closed because the attempt was submitted or its deadline expired. */
    ENDED,

    /** The token lifetime elapsed without any end trigger. */
    EXPIRED;

    /**
     * Tells whether the state is final.
     * @return true for every state but {@link #ACTIVE}
     */
    public boolean isTerminal() {
        return this != ACTIVE;
    }
}
