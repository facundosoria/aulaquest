package ar.edu.utn.frc.tup.p4.assessment.session.domain.exception;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEndReason;

/**
 * Thrown when the token belongs to a session that was revoked (SES-007). It carries
 * the reason of the revocation, which is not a secret: the holder of the token is the
 * one the session was taken from.
 */
@SuppressWarnings("PMD.CommentSize")
public class SessionRevokedException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** Why the session was revoked, or null when it is not known. */
    private final SessionEndReason reason;

    /** Creates the exception with the public message and no known reason. */
    public SessionRevokedException() {
        this(null);
    }

    /**
     * Creates the exception with the public message.
     * @param revocationReason why the session was revoked, or null when it is not known
     */
    public SessionRevokedException(SessionEndReason revocationReason) {
        super("The session was revoked");
        this.reason = revocationReason;
    }

    /**
     * Gives why the session was revoked.
     * @return the reason, or null when it is not known
     */
    public SessionEndReason getReason() {
        return reason;
    }
}
