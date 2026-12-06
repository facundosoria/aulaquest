package ar.edu.utn.frc.tup.p4.parameters;

/**
 * Raised when a message of the administration topic is not JSON at all. It is not retried: the listener parks
 * the record in the dead letter topic because retrying cannot change the outcome.
 */
@SuppressWarnings("PMD.CommentSize")
public class InvalidParameterEventException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param message what is wrong with the message
     * @param cause the parse failure
     */
    public InvalidParameterEventException(String message, Throwable cause) {
        super(message, cause);
    }
}
