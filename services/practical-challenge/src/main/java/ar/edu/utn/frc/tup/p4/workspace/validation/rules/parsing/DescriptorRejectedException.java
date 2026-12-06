package ar.edu.utn.frc.tup.p4.workspace.validation.rules.parsing;

/**
 * Thrown when a descriptor cannot be parsed safely. The message is fixed text: it never echoes the content.
 */
@SuppressWarnings("PMD.CommentSize")
public class DescriptorRejectedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param message fixed description of why the descriptor was rejected
     */
    public DescriptorRejectedException(String message) {
        super(message);
    }
}
