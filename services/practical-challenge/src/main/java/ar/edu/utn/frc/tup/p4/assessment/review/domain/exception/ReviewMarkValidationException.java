package ar.edu.utn.frc.tup.p4.assessment.review.domain.exception;

/**
 * A review mark that breaks a rule the professor can fix: a missing rationale, a
 * severity without corroboration, or a state transition that is not documented.
 */
@SuppressWarnings("PMD.CommentSize")
public class ReviewMarkValidationException extends RuntimeException {

    @java.io.Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param message the safe, user-facing reason
     * @param cause the rejected value, kept for the log
     */
    public ReviewMarkValidationException(String message, Throwable cause) {
        super(message, cause);
    }

    /**
     * Creates the exception without a cause.
     * @param message the safe, user-facing reason
     */
    public ReviewMarkValidationException(String message) {
        super(message);
    }
}
