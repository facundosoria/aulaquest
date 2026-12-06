package ar.edu.utn.frc.tup.p4.assessment.session.domain.exception;

/**
 * Thrown when the session ended or its token lifetime elapsed (SES-006).
 */
@SuppressWarnings("PMD.CommentSize")
public class SessionExpiredException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** Creates the exception with the public message. */
    public SessionExpiredException() {
        super("The session has expired");
    }
}
