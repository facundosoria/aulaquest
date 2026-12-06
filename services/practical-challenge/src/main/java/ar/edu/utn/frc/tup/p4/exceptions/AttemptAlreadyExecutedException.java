package ar.edu.utn.frc.tup.p4.exceptions;

/**
 * Thrown when an attempt that was already sent to the sandbox is
 * submitted for execution again.
 */
public class AttemptAlreadyExecutedException extends RuntimeException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with the id of the attempt already executed.
     * @param attemptId the id of the attempt
     */
    public AttemptAlreadyExecutedException(String attemptId) {
        super("Attempt already sent to the sandbox: " + attemptId);
    }
}
