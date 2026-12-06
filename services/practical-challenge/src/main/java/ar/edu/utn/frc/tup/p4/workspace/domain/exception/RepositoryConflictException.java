package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * Thrown when a reference update is rejected because it is not a fast forward,
 * usually after a concurrent commit has already moved the branch head.
 */
public class RepositoryConflictException extends WorkspaceException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a message.
     * @param message a message that never contains credentials
     */
    public RepositoryConflictException(String message) {
        super(message);
    }

    /**
     * Creates the exception with a message and a cause.
     * @param message a message that never contains credentials
     * @param cause the underlying cause
     */
    public RepositoryConflictException(String message, Throwable cause) {
        super(message, cause);
    }
}
