package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * Raised when the institutional template Git configuration cannot be resolved
 * because the Backoffice dependency is unreachable, times out, answers a server
 * error or returns a malformed payload. The flow must stop before touching Git
 * and may retry later; it must never fall back to properties or to a cohort.
 */
public class OrganizationGitRepositoryUnavailableException extends ProviderTransientException {

    /** Serial version identifier for the exception serialization. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a message.
     * @param message a message that never contains credentials
     */
    public OrganizationGitRepositoryUnavailableException(String message) {
        super(message);
    }

    /**
     * Creates the exception with a message and a cause.
     * @param message a message that never contains credentials
     * @param cause the underlying cause
     */
    public OrganizationGitRepositoryUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
