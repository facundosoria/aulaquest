package ar.edu.utn.frc.tup.p4.assessment.session.domain.exception;

/**
 * Thrown when a session id names no session.
 */
@SuppressWarnings("PMD.CommentSize")
public class SessionNotFoundException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** Creates the exception with the public message. */
    public SessionNotFoundException() {
        super("Session not found");
    }
}
