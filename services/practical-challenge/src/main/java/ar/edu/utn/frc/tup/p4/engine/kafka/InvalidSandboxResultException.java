package ar.edu.utn.frc.tup.p4.engine.kafka;

/**
 * Thrown when a sandbox result cannot be understood: a required field is
 * missing or the numbers do not add up. Retrying the same record cannot fix
 * it, so it is parked in the dead letter topic right away.
 */
public class InvalidSandboxResultException extends RuntimeException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with the reason the result is invalid.
     * @param message what is wrong with the result
     */
    public InvalidSandboxResultException(String message) {
        super(message);
    }

    /**
     * Creates the exception with the reason and its cause.
     * @param message what is wrong with the result
     * @param cause the underlying failure
     */
    public InvalidSandboxResultException(String message, Throwable cause) {
        super(message, cause);
    }
}
