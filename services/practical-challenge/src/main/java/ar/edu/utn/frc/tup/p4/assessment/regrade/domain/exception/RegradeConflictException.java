package ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception;

/**
 * A re-correction that the current state of the attempt or the review does not allow (409).
 */
@SuppressWarnings("PMD.CommentSize")
public class RegradeConflictException extends RuntimeException {

    @java.io.Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param message the safe, user-facing reason
     */
    public RegradeConflictException(String message) {
        super(message);
    }
}
