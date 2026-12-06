package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * Thrown when a file path sent by the editor is not a valid repository
 * relative path and would escape the workspace root.
 */
public class InvalidWorkspacePathException extends WorkspaceException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a message.
     * @param message a message that never contains credentials
     */
    public InvalidWorkspacePathException(String message) {
        super(message);
    }
}
