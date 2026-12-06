package ar.edu.utn.frc.tup.p4.assessment.session.domain;

/**
 * Types of the server-side session events this module appends (CON-100).
 */
public final class SessionEventTypes {

    /** A session became active. */
    public static final String SESSION_STARTED = "SESSION_STARTED";

    /** A new session replaced an active one of the same attempt. */
    public static final String SESSION_SUPERSEDED = "SESSION_SUPERSEDED";

    /** A session was revoked. */
    public static final String SESSION_REVOKED = "SESSION_REVOKED";

    /** The session ended because its attempt was submitted or its deadline expired. */
    public static final String SESSION_ENDED = "SESSION_ENDED";

    /** The session went online or offline. */
    public static final String SESSION_STATE_CHANGED = "SESSION_STATE_CHANGED";

    /** The consent of the student was recorded. */
    public static final String SESSION_CONSENT_RECORDED = "SESSION_CONSENT_RECORDED";

    /** The attempt was frozen by submit (CON-208) or by its deadline (SES-015). */
    public static final String ATTEMPT_FROZEN = "ATTEMPT_FROZEN";

    private SessionEventTypes() {
    }
}
