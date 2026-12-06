package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * Thrown when no provider adapter is registered for the requested provider
 * type, or when the configured type is not a known provider.
 */
public class UnsupportedProviderException extends WorkspaceException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a message.
     * @param message a message that never contains credentials
     */
    public UnsupportedProviderException(String message) {
        super(message);
    }

    /**
     * Creates the exception with a message and a cause.
     * @param message a message that never contains credentials
     * @param cause the underlying cause
     */
    public UnsupportedProviderException(String message, Throwable cause) {
        super(message, cause);
    }
}
