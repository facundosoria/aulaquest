package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * Thrown when a platform service asks for a repository token outside the
 * authorized GitHub organization. The provider never mints a token for a
 * repository the platform does not own.
 */
public class GitHubTokenScopeException extends WorkspaceException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a message.
     * @param message a message that never contains credentials
     */
    public GitHubTokenScopeException(String message) {
        super(message);
    }
}
