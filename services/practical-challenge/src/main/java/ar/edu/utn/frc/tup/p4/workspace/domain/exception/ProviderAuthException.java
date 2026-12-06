package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * Thrown when the provider rejects the credentials or the GitHub App lacks the
 * permission required for the requested operation.
 */
public class ProviderAuthException extends WorkspaceException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a message.
     * @param message a message that never contains credentials
     */
    public ProviderAuthException(String message) {
        super(message);
    }

    /**
     * Creates an authentication failure while retaining its underlying cause.
     * @param message safe description of the failure
     * @param cause underlying provider response or parsing error
     */
    public ProviderAuthException(String message, Throwable cause) {
        super(message, cause);
    }
}
