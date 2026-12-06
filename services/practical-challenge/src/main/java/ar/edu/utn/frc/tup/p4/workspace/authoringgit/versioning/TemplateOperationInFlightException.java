package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

/**
 * The same {@code operation_id} belongs to a template write that is still running. The caller should repeat the
 * same request shortly: once the write finishes, the repeat returns its stored result.
 */
@SuppressWarnings("PMD.CommentSize")
public class TemplateOperationInFlightException extends TemplateWriteBusyException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param message a message without credentials
     */
    public TemplateOperationInFlightException(String message) {
        super(message);
    }
}
