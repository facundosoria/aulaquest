package ar.edu.utn.frc.tup.p4.assessment.session.domain.exception;

/**
 * Thrown when a request carries no session token, or one that was never issued (CON-201).
 */
@SuppressWarnings("PMD.CommentSize")
public class SessionTokenInvalidException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** Creates the exception with the public message. */
    public SessionTokenInvalidException() {
        super("The session token is missing or not valid");
    }
}
