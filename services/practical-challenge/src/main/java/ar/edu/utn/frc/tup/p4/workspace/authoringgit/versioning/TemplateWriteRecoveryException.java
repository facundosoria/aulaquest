package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceException;

/**
 * A pending write cannot be reconciled because the authoritative upstream map
 * could not be read, or because quiescence of the previous writer was not
 * proven. New writes stay blocked; this is not a definitive failure.
 */
public class TemplateWriteRecoveryException extends WorkspaceException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param message a message without credentials
     */
    public TemplateWriteRecoveryException(String message) {
        super(message);
    }

    /**
     * Creates the exception with its cause.
     * @param message a message without credentials
     * @param cause the underlying cause
     */
    public TemplateWriteRecoveryException(String message, Throwable cause) {
        super(message, cause);
    }
}
