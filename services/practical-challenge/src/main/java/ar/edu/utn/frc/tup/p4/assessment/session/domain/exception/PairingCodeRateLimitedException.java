package ar.edu.utn.frc.tup.p4.assessment.session.domain.exception;

/**
 * Thrown when an attempt asked for more pairing codes than the limit allows.
 */
public class PairingCodeRateLimitedException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** Seconds the caller should wait before asking again. */
    private final long retryAfterSeconds;

    /**
     * Creates the exception.
     * @param waitSeconds seconds until the oldest counted code leaves the window
     */
    public PairingCodeRateLimitedException(long waitSeconds) {
        super("Too many pairing codes were requested for this attempt");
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
