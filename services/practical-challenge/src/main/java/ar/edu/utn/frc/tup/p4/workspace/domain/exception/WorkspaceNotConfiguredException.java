package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * Thrown when the Git workspace module cannot operate because a required piece
 * of configuration or integration is still missing.
 */
public class WorkspaceNotConfiguredException extends WorkspaceException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a message.
     * @param message a message that never contains credentials
     */
    public WorkspaceNotConfiguredException(String message) {
        super(message);
    }

    /**
     * Creates a sanitized configuration error while retaining its internal cause.
     * @param message the safe client-facing detail
     * @param cause the original configuration failure
     */
    public WorkspaceNotConfiguredException(String message, Throwable cause) {
        super(message, cause);
    }
}
