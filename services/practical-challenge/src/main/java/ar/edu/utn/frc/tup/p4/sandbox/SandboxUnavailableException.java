package ar.edu.utn.frc.tup.p4.sandbox;

/**
 * Thrown by a {@link SandboxExecutionClient} when the sandbox environment
 * cannot be reached (network failure, timeout, or a 5xx from the sandbox
 * itself).
 */
public class SandboxUnavailableException extends RuntimeException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a message.
     * @param message a message describing why the sandbox was unreachable
     */
    public SandboxUnavailableException(String message) {
        super(message);
    }

    /**
     * Creates the exception with a message and its cause.
     * @param message a message describing why the sandbox was unreachable
     * @param cause the underlying failure
     */
    public SandboxUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
