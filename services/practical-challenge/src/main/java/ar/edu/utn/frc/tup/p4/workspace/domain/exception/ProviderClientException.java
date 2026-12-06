package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * Thrown when the provider rejects a request with a client side error (4xx
 * other than 429). It is not transient, so the retry policy propagates it
 * without repeating the call.
 */
public class ProviderClientException extends WorkspaceException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a message.
     * @param message a message that never contains credentials
     */
    public ProviderClientException(String message) {
        super(message);
    }

    /**
     * Creates the exception with a message and a cause.
     * @param message a message that never contains credentials
     * @param cause the underlying cause
     */
    public ProviderClientException(String message, Throwable cause) {
        super(message, cause);
    }
}
