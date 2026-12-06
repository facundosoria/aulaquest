package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * Raised when Backoffice reports that the institutional template Git integration
 * exists but is not operable (HTTP {@code 409}). It is a definite answer: even
 * if a previous call resolved a configuration, the flow must stop and must
 * never serve a stale or cached value.
 */
public class OrganizationGitRepositoryInoperableException extends RepositoryConflictException {

    /** Serial version identifier for the exception serialization. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a message.
     * @param message a message that never contains credentials
     */
    public OrganizationGitRepositoryInoperableException(String message) {
        super(message);
    }

    /**
     * Creates the exception with a message and a cause.
     * @param message a message that never contains credentials
     * @param cause the underlying cause
     */
    public OrganizationGitRepositoryInoperableException(String message, Throwable cause) {
        super(message, cause);
    }
}
