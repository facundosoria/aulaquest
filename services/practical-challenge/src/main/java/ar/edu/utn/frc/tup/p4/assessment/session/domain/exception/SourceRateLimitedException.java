package ar.edu.utn.frc.tup.p4.assessment.session.domain.exception;

/**
 * Thrown when one source made more requests to a public assessment route than the
 * limit allows (SES-002).
 */
public class SourceRateLimitedException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** Seconds the caller should wait before asking again. */
    private final long retryAfterSeconds;

    /**
     * Creates the exception.
     * @param waitSeconds seconds until the oldest counted request leaves the window
     */
    public SourceRateLimitedException(long waitSeconds) {
        super("Too many requests from this source");
        this.retryAfterSeconds = waitSeconds;
    }

    /**
     * Gives the wait the caller is asked to respect.
     * @return seconds to wait, at least one
     */
    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
