package ar.edu.utn.frc.tup.p4.assessment.review.domain.exception;

/**
 * A code review operation that the current state of the review does not allow.
 */
public class CodeReviewConflictException extends RuntimeException {

    @java.io.Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param message the safe, user-facing reason
     */
    public CodeReviewConflictException(String message) {
        super(message);
    }
}
