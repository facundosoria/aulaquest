package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * Base type for every error raised by the Git workspace module. It is
 * unchecked so adapters can translate provider failures without polluting the
 * domain signatures, and it must never carry a secret or a token.
 */
public class WorkspaceException extends RuntimeException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a message.
     * @param message a message that never contains credentials
     */
    public WorkspaceException(String message) {
        super(message);
    }

    /**
     * Creates the exception with a message and a cause.
     * @param message a message that never contains credentials
     * @param cause the underlying cause
     */
    public WorkspaceException(String message, Throwable cause) {
        super(message, cause);
    }
}
