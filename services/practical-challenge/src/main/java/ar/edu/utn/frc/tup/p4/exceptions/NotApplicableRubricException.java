package ar.edu.utn.frc.tup.p4.exceptions;

/**
 * A rubric that weighs a dimension, or selects a style criterion, that the
 * language of the challenge cannot produce. It is a kind of invalid rubric with
 * its own stable code, so a client can tell it from the other rejections.
 */
public class NotApplicableRubricException extends InvalidEvaluationRubricException {

    /** Serialization version of the exception. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the rejection.
     * @param message the actionable explanation of what does not apply
     */
    public NotApplicableRubricException(String message) {
        super(message);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public PracticalErrorCode code() {
        return PracticalErrorCode.PRACTICAL_EVALUATION_RUBRIC_NOT_APPLICABLE;
    }
}
