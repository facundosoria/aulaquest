package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * A template file save arrived without the mandatory commit message. The
 * message is part of the request body, not a query parameter, and a blank
 * value is rejected before any database or provider write.
 */
public class InvalidCommitMessageException extends WorkspaceException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the missing-message failure.
     */
    public InvalidCommitMessageException() {
        super("The commit message is required");
    }
}
