package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * Thrown when a template save reached the tests branch but not the main
 * branch. The tests of the challenge were written while its starter and
 * statement were not, so the version of the challenge is not recorded. Saving
 * again writes the same content and completes the commit.
 */
public class TemplateCommitIncompleteException extends WorkspaceException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a message and the cause of the failure.
     * @param message a message that never contains credentials
     * @param cause the failure of the main branch commit
     */
    public TemplateCommitIncompleteException(String message, Throwable cause) {
        super(message, cause);
    }
}
