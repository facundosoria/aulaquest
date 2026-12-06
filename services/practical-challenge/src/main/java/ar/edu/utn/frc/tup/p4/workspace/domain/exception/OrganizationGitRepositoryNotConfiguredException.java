package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * Raised when Backoffice reports that no institutional template Git integration is
 * configured (HTTP {@code 404}). The flow must stop before touching Git and
 * must never fall back to properties or to a cohort configuration.
 */
public class OrganizationGitRepositoryNotConfiguredException extends WorkspaceNotConfiguredException {

    /** Serial version identifier for the exception serialization. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a message.
     * @param message a message that never contains credentials
     */
    public OrganizationGitRepositoryNotConfiguredException(String message) {
        super(message);
    }

    /**
     * Creates the exception with a message and a cause.
     * @param message a message that never contains credentials
     * @param cause the underlying cause
     */
    public OrganizationGitRepositoryNotConfiguredException(String message, Throwable cause) {
        super(message, cause);
    }
}
