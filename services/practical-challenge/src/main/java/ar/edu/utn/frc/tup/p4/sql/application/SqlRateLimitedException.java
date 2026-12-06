package ar.edu.utn.frc.tup.p4.sql.application;

/**
 * Thrown when a student asks to run scripts more often than allowed.
 */
public class SqlRateLimitedException extends RuntimeException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Seconds until the student may run again.
     */
    private final long retryAfterSeconds;

    /**
     * Creates the exception.
     * @param message what is limited, safe to show
     * @param retryAfter seconds until the student may run again
     */
    public SqlRateLimitedException(String message, long retryAfter) {
        super(message);
        this.retryAfterSeconds = retryAfter;
    }

    /**
     * Seconds until the student may run again.
     * @return the wait, at least one second
     */
    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
