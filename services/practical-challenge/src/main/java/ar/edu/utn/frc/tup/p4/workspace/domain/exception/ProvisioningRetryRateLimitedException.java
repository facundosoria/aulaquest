package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * Thrown when a professor requests more provisioning retries of one challenge
 * than the configured window allows. It carries the seconds of the
 * {@code Retry-After} hint, so the caller can back off instead of hammering the
 * endpoint.
 */
public class ProvisioningRetryRateLimitedException extends WorkspaceException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Seconds the caller should wait before asking again.
     */
    private final int retryAfterSeconds;

    /**
     * Creates the exception.
     * @param challengeId the challenge id
     * @param seconds seconds of {@code Retry-After}
     */
    public ProvisioningRetryRateLimitedException(String challengeId, int seconds) {
        super("Too many provisioning retries were requested for challenge " + challengeId
                + "; try again later");
        this.retryAfterSeconds = seconds;
    }

    /**
     * Returns the seconds of the {@code Retry-After} hint.
     * @return the seconds, always positive
     */
    public int getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
