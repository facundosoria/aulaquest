package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;

/**
 * An {@code operation_id} that already finished is repeated with a different payload. The stored result belongs to
 * another request, so it is never returned for this one.
 */
@SuppressWarnings("PMD.CommentSize")
public class TemplateOperationPayloadMismatchException extends RepositoryConflictException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param message a message without credentials
     */
    public TemplateOperationPayloadMismatchException(String message) {
        super(message);
    }
}
