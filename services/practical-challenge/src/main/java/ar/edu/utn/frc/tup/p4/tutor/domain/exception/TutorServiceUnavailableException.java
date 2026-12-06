package ar.edu.utn.frc.tup.p4.tutor.domain.exception;

/**
 * Thrown when the configured tutor provider cannot process a message.
 */
public class TutorServiceUnavailableException extends RuntimeException {

    /**
     * Serial version identifier.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a safe message.
     * @param message the provider failure
     */
    public TutorServiceUnavailableException(String message) {
        super(message);
    }

    /**
     * Creates the exception with a safe message and its cause.
     * @param message the provider failure
     * @param cause the underlying provider error
     */
    public TutorServiceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
