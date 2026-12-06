package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * A repository name cannot be derived or reserved safely from the trusted
 * challenge, professor and student data.
 */
public class InvalidRepositoryNameException extends WorkspaceException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a safe message.
     * @param message explanation that never contains credentials
     */
    public InvalidRepositoryNameException(String message) {
        super(message);
    }
}
