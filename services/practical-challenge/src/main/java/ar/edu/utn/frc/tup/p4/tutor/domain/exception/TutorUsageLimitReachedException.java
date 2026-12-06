package ar.edu.utn.frc.tup.p4.tutor.domain.exception;

/**
 * Raised when the tutor provider rejects a new interaction because the usage
 * allowance for the conversation has been exhausted.
 */
public class TutorUsageLimitReachedException extends RuntimeException {

    /**
     * Serial version identifier.
     */
    private static final long serialVersionUID = 1L;
    /** Upstream Retry-After value, preserved without inventing a quota reset. */
    private final String upstreamRetryAfter;

    /**
     * Creates the stable domain error exposed by the tutor API.
     */
    public TutorUsageLimitReachedException() {
        this(null, null);
    }

    /**
     * @param retryAfterValue upstream quota retry metadata
     * @param cause underlying provider rejection
     */
    public TutorUsageLimitReachedException(String retryAfterValue, Throwable cause) {
        super("The AI tutor usage limit has been reached", cause);
        this.upstreamRetryAfter = retryAfterValue;
    }

    /** @return upstream Retry-After, or null */
    public String retryAfter() {
        return upstreamRetryAfter;
    }
}
