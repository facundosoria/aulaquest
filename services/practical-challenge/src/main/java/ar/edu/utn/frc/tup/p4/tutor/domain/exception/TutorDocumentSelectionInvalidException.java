package ar.edu.utn.frc.tup.p4.tutor.domain.exception;

/**
 * Thrown when the material selected for a tutor message is not usable.
 */
public class TutorDocumentSelectionInvalidException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a safe message.
     * @param message why the selection is rejected
     */
    public TutorDocumentSelectionInvalidException(String message) {
        super(message);
    }

    /**
     * Creates the exception with a safe message and its cause.
     * @param message why the selection is rejected
     * @param cause the provider rejection
     */
    public TutorDocumentSelectionInvalidException(String message, Throwable cause) {
        super(message, cause);
    }
}
