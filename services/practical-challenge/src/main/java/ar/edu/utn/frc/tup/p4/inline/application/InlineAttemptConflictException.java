package ar.edu.utn.frc.tup.p4.inline.application;

import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

/**
 * Thrown when an inline attempt operation conflicts with the state of the
 * attempt or of its challenge. It carries the error code of the 409.
 */
public class InlineAttemptConflictException extends RuntimeException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Error code of the 409 response.
     */
    private final PracticalErrorCode code;

    /**
     * Creates the exception.
     * @param errorCode the error code of the conflict
     * @param message the detail of the conflict
     */
    public InlineAttemptConflictException(PracticalErrorCode errorCode, String message) {
        super(message);
        this.code = errorCode;
    }

    /**
     * Creates the exception with the failure that caused it.
     * @param errorCode the error code
     * @param message the detail of the conflict
     * @param cause the failure that caused it
     */
    public InlineAttemptConflictException(PracticalErrorCode errorCode, String message, Throwable cause) {
        super(message, cause);
        this.code = errorCode;
    }

    /**
     * Returns the error code of the 409 response.
     * @return the code
     */
    public PracticalErrorCode getCode() {
        return code;
    }

    /**
     * Returns the problem type slug of the 409 response.
     * @return the slug of the code
     */
    public String getSlug() {
        return code.legacySlug();
    }
}
