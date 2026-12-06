package ar.edu.utn.frc.tup.p4.assessment.review.domain.exception;

/**
 * The attempt cannot be opened in the desktop reviewer mode: it has no frozen submission or its
 * review mode does not run a composition.
 */
@SuppressWarnings("PMD.CommentSize")
public class ReviewNotAvailableException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the refusal.
     * @param message the reason, safe to show to the teacher
     */
    public ReviewNotAvailableException(String message) {
        super(message);
    }

    /**
     * Creates the refusal while retaining the cause that produced it.
     * @param message the reason, safe to show to the teacher
     * @param cause the underlying failure
     */
    public ReviewNotAvailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
