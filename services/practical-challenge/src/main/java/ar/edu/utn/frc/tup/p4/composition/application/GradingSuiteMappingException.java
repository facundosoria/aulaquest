package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

/**
 * The suites of {@code tests/grading.yml} cannot be correlated with one evaluated component each, so the template is
 * refused instead of storing a grading file the Sandbox would reject. The message names the suite and the folders,
 * never an absolute path.
 */
@SuppressWarnings("PMD.CommentSize")
public class GradingSuiteMappingException extends RuntimeException {

    /** Serial version identifier for the exception serialization. */
    private static final long serialVersionUID = 1L;

    /** Stable code of the refusal. */
    private final PracticalErrorCode refusalCode;

    /**
     * Creates the refusal.
     * @param errorCode stable code of the refusal
     * @param message what the professor has to change
     */
    public GradingSuiteMappingException(PracticalErrorCode errorCode, String message) {
        super(message);
        this.refusalCode = errorCode;
    }

    /**
     * Returns the stable code of the refusal.
     * @return the code
     */
    public PracticalErrorCode code() {
        return refusalCode;
    }
}
