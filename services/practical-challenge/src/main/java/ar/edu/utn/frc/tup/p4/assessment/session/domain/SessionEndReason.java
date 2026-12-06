package ar.edu.utn.frc.tup.p4.assessment.session.domain;

/**
 * Why a session stopped (CON-301). The first three revoke it, the last two end it:
 * a submit or a deadline never revoke a session.
 */
public enum SessionEndReason {

    /** The student logged out of the app. */
    LOGOUT,

    /** An administrator revoked the session. */
    ADMIN,

    /** A newer session of the same attempt replaced it. */
    SUPERSEDED,

    /** The attempt was technically aborted, so its session is revoked at once. */
    TECHNICAL_ABORT,

    /** The attempt was submitted. */
    SUBMIT,

    /** The attempt deadline expired. */
    EXPIRED;

    /**
     * Tells whether this reason revokes the session.
     * @return true for {@link #LOGOUT}, {@link #ADMIN}, {@link #SUPERSEDED} and
     *         {@link #TECHNICAL_ABORT}
     */
    public boolean revokes() {
        return this == LOGOUT || this == ADMIN || this == SUPERSEDED || this == TECHNICAL_ABORT;
    }
}
