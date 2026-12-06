package ar.edu.utn.frc.tup.p4.assessment.review.domain.exception;

/**
 * A review session operation the current state does not allow, such as extending outside its last
 * minutes or beyond its maximum duration.
 */
@SuppressWarnings("PMD.CommentSize")
public class ReviewSessionConflictException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the conflict.
     * @param message reason of the refusal
     */
    public ReviewSessionConflictException(String message) {
        super(message);
    }
}
