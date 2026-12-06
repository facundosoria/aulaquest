package ar.edu.utn.frc.tup.p4.assessment.git.domain;

/**
 * A rejection of Git transport (GIT-007) or of a receive outside its deadline
 * reservation. The message is safe to show to the client: it never carries a
 * token, a challenge or an upstream URL.
 */
@SuppressWarnings("PMD.AvoidFieldNameMatchingMethodName")
public class GitProxyException extends RuntimeException {

    /** Serial form of the error. */
    private static final long serialVersionUID = 1L;

    /** The failure that decides the HTTP status and the slug. */
    private final GitProxyFailure failure;

    /**
     * Creates the exception with a safe message.
     * @param reason the transport failure
     * @param message the safe message
     */
    public GitProxyException(GitProxyFailure reason, String message) {
        super(message);
        this.failure = reason;
    }

    /**
     * Creates the exception with a safe message and underlying cause.
     * @param reason the transport failure
     * @param message the safe message
     * @param cause the underlying failure
     */
    public GitProxyException(GitProxyFailure reason, String message, Throwable cause) {
        super(message, cause);
        this.failure = reason;
    }

    /**
     * Creates the exception with the failure's slug as message.
     * @param reason the transport failure
     */
    public GitProxyException(GitProxyFailure reason) {
        this(reason, reason.slug());
    }

    /**
     * Gives the failure that decides the answer.
     * @return the failure
     */
    public GitProxyFailure failure() {
        return failure;
    }
}
