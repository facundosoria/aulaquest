package ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception;

/**
 * Raised when a criterion or dimension grade adjustment cannot proceed because the attempt lacks a
 * compatible frozen baseline or applicable entries.
 */
@SuppressWarnings("PMD.CommentSize")
public class GradeAdjustmentCriteriaUnavailableException extends GradeAdjustmentConflictException {

    @java.io.Serial
    private static final long serialVersionUID = 1L;

    /** Wire field name associated with the unavailable request ({@code criteria} or {@code dimensions}). */
    private final String rejectedField;

    /**
     * Creates the exception with an explanatory detail message.
     * @param message why criteria or dimension adjustment is unavailable
     */
    public GradeAdjustmentCriteriaUnavailableException(String message) {
        this(message, null);
    }

    /**
     * Creates the exception with an explanatory detail message and the rejected request field.
     * @param message why criteria or dimension adjustment is unavailable
     * @param targetField the requested field ({@code criteria} or {@code dimensions}), or {@code null}
     */
    public GradeAdjustmentCriteriaUnavailableException(String message, String targetField) {
        super(message);
        this.rejectedField = targetField;
    }

    /**
     * Returns the requested field that could not be resolved, if known.
     * @return {@code criteria}, {@code dimensions}, or {@code null}
     */
    public String field() {
        return rejectedField;
    }
}
