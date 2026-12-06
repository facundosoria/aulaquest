package ar.edu.utn.frc.tup.p4.sql.application;

/**
 * Thrown when the service has no capacity to run SQL right now. The work was
 * not done and nothing was stored, so the caller can try again.
 */
public class SqlUnavailableException extends RuntimeException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param message what could not be done, safe to show
     */
    public SqlUnavailableException(String message) {
        super(message);
    }
}
