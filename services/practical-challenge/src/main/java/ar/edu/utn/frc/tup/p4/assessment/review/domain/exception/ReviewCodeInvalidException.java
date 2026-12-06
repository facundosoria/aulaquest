package ar.edu.utn.frc.tup.p4.assessment.review.domain.exception;

/**
 * A review code that cannot be exchanged: unknown, malformed, already used, expired or replaced.
 * The same answer covers every case, so a caller cannot tell which one it hit.
 */
@SuppressWarnings("PMD.CommentSize")
public class ReviewCodeInvalidException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** Creates the refusal without a message that could carry the code. */
    public ReviewCodeInvalidException() {
        super("The review code is not valid or has expired.");
    }
}
