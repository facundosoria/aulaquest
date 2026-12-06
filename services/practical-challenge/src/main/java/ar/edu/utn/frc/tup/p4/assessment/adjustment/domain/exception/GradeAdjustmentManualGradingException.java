package ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception;

/**
 * A grade adjustment on an attempt that the Motor grades by hand ({@code MANUAL} or {@code MIXED}). The grade of
 * such an attempt is set by the teacher in the Motor, so this service does not rectify it.
 */
@SuppressWarnings("PMD.CommentSize")
public class GradeAdjustmentManualGradingException extends GradeAdjustmentConflictException {

    @java.io.Serial
    private static final long serialVersionUID = 1L;

    /** Safe, user-facing reason. */
    public static final String MESSAGE =
            "The grade of this attempt is set by the teacher in the Motor, so it cannot be adjusted here.";

    /**
     * Creates the exception.
     */
    public GradeAdjustmentManualGradingException() {
        super(MESSAGE);
    }
}
