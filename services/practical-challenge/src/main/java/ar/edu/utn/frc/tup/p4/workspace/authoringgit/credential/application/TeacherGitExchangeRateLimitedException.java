package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

/**
 * Thrown when a source, or every source together, made too many bootstrap
 * exchange attempts inside the configured window.
 */
public class TeacherGitExchangeRateLimitedException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** Seconds the caller should wait before asking again. */
    private final long retryAfterSeconds;

    /**
     * Creates the exception.
     * @param waitSeconds seconds until the oldest attempt leaves the window
     */
    public TeacherGitExchangeRateLimitedException(long waitSeconds) {
        super("Too many teacher Git bootstrap attempts");
        this.retryAfterSeconds = waitSeconds;
    }

    /**
     * Returns the wait the caller is asked to respect.
     * @return seconds to wait, at least one
     */
    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
