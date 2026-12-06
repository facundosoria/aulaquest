package ar.edu.utn.frc.tup.p4.engine.kafka;

/**
 * Thrown when the result of a finished run cannot be read from the sandbox:
 * the gateway or the sandbox failed, or the answer had no body. It may pass
 * on its own, so the record is retried before it is parked.
 */
public class SandboxResultUnavailableException extends RuntimeException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with the reason and its cause.
     * @param message why the result could not be read
     * @param cause the underlying failure
     */
    public SandboxResultUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }

    /**
     * Creates the exception with the reason.
     * @param message why the result could not be read
     */
    public SandboxResultUnavailableException(String message) {
        super(message);
    }
}
