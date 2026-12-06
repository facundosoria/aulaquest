package ar.edu.utn.frc.tup.p4.exceptions;

/** Invalid, unavailable or incompatible rubric selection. */
public class InvalidEvaluationRubricException extends RuntimeException {

    /** Serialization version of the exception. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates an actionable validation error without exposing another challenge.
     * @param message the actionable explanation of the rejection
     */
    public InvalidEvaluationRubricException(String message) {
        super(message);
    }

    /**
     * Creates the error keeping the failure that caused it.
     * @param message the actionable explanation of the rejection
     * @param cause the underlying failure
     */
    public InvalidEvaluationRubricException(String message, Throwable cause) {
        super(message, cause);
    }

    /**
     * The stable code the rejection is answered with.
     * @return the code of this kind of rejection
     */
    public PracticalErrorCode code() {
        return PracticalErrorCode.PRACTICAL_EVALUATION_RUBRIC_INVALID;
    }
}
