package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * Thrown when a template snapshot was asked for a challenge type that does not
 * exist, has no repository-backed template, or has no base template configured.
 */
public class TemplateSnapshotNotFoundException extends WorkspaceException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a message.
     * @param message a message that never contains credentials
     */
    public TemplateSnapshotNotFoundException(String message) {
        super(message);
    }

    /**
     * Creates the exception with a message and the failure that caused it.
     * @param message a message that never contains credentials
     * @param cause the original failure
     */
    public TemplateSnapshotNotFoundException(String message, Throwable cause) {
        super(message, cause);
    }
}
