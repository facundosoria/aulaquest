package ar.edu.utn.frc.tup.p4.assessment.review.domain.exception;

/**
 * A review token that is absent, unknown, from another review or expired.
 */
@SuppressWarnings("PMD.CommentSize")
public class ReviewTokenInvalidException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** Creates the refusal without echoing the token. */
    public ReviewTokenInvalidException() {
        super("The review session is not valid or has expired.");
    }
}
