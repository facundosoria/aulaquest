package ar.edu.utn.frc.tup.p4.engine.kafka;

/**
 * Thrown when the sandbox does not know the run whose result was asked for
 * (yet, or any more). Unlike a plain {@link SandboxResultUnavailableException},
 * it is not retried or parked: the correction stays partial and the sweeper keeps reading it.
 */
@SuppressWarnings("PMD.CommentSize")
public class SandboxResultNotFoundException extends SandboxResultUnavailableException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with the reason and its cause.
     * @param message why the run is considered lost
     * @param cause the underlying failure
     */
    public SandboxResultNotFoundException(String message, Throwable cause) {
        super(message, cause);
    }
}
