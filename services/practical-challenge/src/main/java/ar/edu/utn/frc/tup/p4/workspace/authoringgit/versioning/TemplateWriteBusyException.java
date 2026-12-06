package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;

/**
 * Another write holds the exclusive guard of the challenge, the same operation
 * already reached a terminal state, or an expired pending write cannot yet be
 * reconciled safely. The caller must not write upstream.
 */
public class TemplateWriteBusyException extends RepositoryConflictException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param message a message without credentials
     */
    public TemplateWriteBusyException(String message) {
        super(message);
    }
}
