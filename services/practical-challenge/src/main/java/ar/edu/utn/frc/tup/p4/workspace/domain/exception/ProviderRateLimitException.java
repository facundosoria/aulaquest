package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * Thrown when the provider signals that the rate limit has been exceeded.
 */
public class ProviderRateLimitException extends WorkspaceException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Seconds the caller should wait before retrying.
     */
    private final long retryAfterSeconds;

    /**
     * Creates the exception with a message and the retry hint.
     * @param message a message that never contains credentials
     * @param retryAfter seconds to wait before retrying
     */
    public ProviderRateLimitException(String message, long retryAfter) {
        super(message);
        this.retryAfterSeconds = retryAfter;
    }

    /**
     * Returns the seconds the caller should wait before retrying.
     * @return the retry-after delay in seconds
     */
    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
