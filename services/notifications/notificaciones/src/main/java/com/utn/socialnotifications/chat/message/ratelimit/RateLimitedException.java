package com.utn.socialnotifications.chat.message.ratelimit;

/**
 * The author sent too fast.
 */
@SuppressWarnings("PMD.AvoidFieldNameMatchingMethodName")
public final class RateLimitedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Seconds until the author may try again. */
    private final long retryAfterSeconds;

    /**
     * Creates the refusal.
     *
     * @param secondsToWait seconds until the author may try again, at least 1.
     */
    public RateLimitedException(final long secondsToWait) {
        super("RATE_LIMITED");
        this.retryAfterSeconds = Math.max(1, secondsToWait);
    }

    /**
     * Seconds the client has to wait.
     *
     * @return seconds, at least 1.
     */
    public long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
