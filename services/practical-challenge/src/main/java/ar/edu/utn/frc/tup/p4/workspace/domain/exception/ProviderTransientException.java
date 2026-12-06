package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * Thrown when a provider call fails with a server side error (5xx) or a
 * timeout. It marks a transient failure, so the retry policy is allowed to
 * repeat the call after an exponential backoff.
 */
public class ProviderTransientException extends WorkspaceException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a message.
     * @param message a message that never contains credentials
     */
    public ProviderTransientException(String message) {
        super(message);
    }

    /**
     * Creates the exception with a message and a cause.
     * @param message a message that never contains credentials
     * @param cause the underlying cause
     */
    public ProviderTransientException(String message, Throwable cause) {
        super(message, cause);
    }
}
