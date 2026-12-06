package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;

/**
 * The observed base of a write is stale, a touched ref does not match it, or
 * the operation's own journal disagrees with the lease. It is a recoverable
 * conflict: the caller must fetch or reload, synchronize and retry.
 */
public class TemplateRefConflictException extends RepositoryConflictException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param message a message without credentials
     */
    public TemplateRefConflictException(String message) {
        super(message);
    }
}
