package ar.edu.utn.frc.tup.p4.clients;

/**
 * Controlled failure reading a GitHub repository. The reason is stable
 * so the content service maps it to its error code without parsing messages,
 * and no GitHub response body ever travels in it.
 */
public class GitHubRepositoryException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Stable reasons of a failed read. */
    public enum Reason {

        /** The repository does not exist, is private or was blocked. */
        NOT_FOUND,

        /** The branch, tag or commit does not exist, or the repository is empty. */
        REF_NOT_FOUND,

        /** GitHub's quota for this service is spent until the reset. */
        RATE_LIMITED,

        /** GitHub could not be reached or answered something unexpected. */
        UNAVAILABLE,

        /** GitHub rejected the teacher's token: wrong, expired or without access. */
        TOKEN_REJECTED,

        /** The repository is larger than what this service downloads. */
        TOO_LARGE
    }

    /** Stable reason of the failure. */
    private final Reason reason;

    /** Seconds until GitHub accepts calls again; only for RATE_LIMITED. */
    private final Long retryAfterSeconds;

    /**
     * @param paramReason stable reason
     * @param retryAfter seconds until GitHub accepts calls again, or {@code null}
     * @param cause what failed, kept for the logs only
     */
    public GitHubRepositoryException(Reason paramReason, Long retryAfter, Throwable cause) {
        super("GitHub repository read failed: " + paramReason, cause);
        this.reason = paramReason;
        this.retryAfterSeconds = retryAfter;
    }

    /**
     * @param paramReason stable reason
     */
    public GitHubRepositoryException(Reason paramReason) {
        this(paramReason, null, null);
    }

    /**
     * @return the stable reason
     */
    public Reason getReason() {
        return reason;
    }

    /**
     * @return seconds until GitHub accepts calls again, or {@code null}
     */
    public Long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
