package ar.edu.utn.frc.tup.p4.assessment.session.domain.exception;

/**
 * Thrown when a renewal is not signed by the device key of the session, or its
 * signing time is stale or repeats an earlier one (SES-006). The token is not rotated.
 */
@SuppressWarnings("PMD.CommentSize")
public class SignatureInvalidException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** Creates the exception with the public message. */
    public SignatureInvalidException() {
        super("The renewal is not signed by the device of the session");
    }
}
