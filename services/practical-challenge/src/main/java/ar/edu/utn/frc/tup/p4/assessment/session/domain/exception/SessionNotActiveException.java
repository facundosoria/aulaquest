package ar.edu.utn.frc.tup.p4.assessment.session.domain.exception;

/**
 * Thrown when a session is revoked or logged out but it is no longer active.
 */
public class SessionNotActiveException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** Creates the exception with the public message. */
    public SessionNotActiveException() {
        super("The session is not active");
    }
}
