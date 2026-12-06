package ar.edu.utn.frc.tup.p4.exceptions;

/**
 * Thrown when a decision does not apply to the state of a bulk grade
 * recalculation, such as resolving an attempt that is not in conflict.
 */
public class GradingRecalculationConflictException extends RuntimeException {

    /** Serial version identifier for the exception serialization. */
    private static final long serialVersionUID = 1L;

    /** Machine-readable code returned for this conflict. */
    private final PracticalErrorCode errorCode;

    /**
     * Creates the exception.
     * @param message why the decision does not apply
     */
    public GradingRecalculationConflictException(String message) {
        this(PracticalErrorCode.PRACTICAL_GRADING_RECALCULATION_CONFLICT, message);
    }

    /**
     * Creates a conflict with a specific machine-readable code.
     * @param code the error code
     * @param message why the decision does not apply
     */
    public GradingRecalculationConflictException(PracticalErrorCode code, String message) {
        super(message);
        this.errorCode = code;
    }

    /**
     * Returns the machine-readable error code.
     * @return the error code
     */
    public final PracticalErrorCode getErrorCode() {
        return errorCode;
    }
}
