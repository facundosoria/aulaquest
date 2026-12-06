package ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception;

/**
 * A grade adjustment that the current state of the attempt does not allow, such as an attempt
 * without a final correction to adjust.
 */
@SuppressWarnings("PMD.CommentSize")
public class GradeAdjustmentConflictException extends RuntimeException {

    @java.io.Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param message the safe, user-facing reason
     */
    public GradeAdjustmentConflictException(String message) {
        super(message);
    }
}
