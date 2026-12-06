package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;

/**
 * The first attempt of this {@code operation_id} answered an error after it had already moved some branch, so the
 * save is final in the repository but was never confirmed to the caller. Repeating the same request cannot finish
 * it, and it must not be answered with a success: the editor reloads the template and saves again under a new
 * {@code operation_id}.
 */
@SuppressWarnings("PMD.CommentSize")
public class TemplateOperationNotCompletedException extends RepositoryConflictException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param message a message without credentials
     */
    public TemplateOperationNotCompletedException(String message) {
        super(message);
    }
}
