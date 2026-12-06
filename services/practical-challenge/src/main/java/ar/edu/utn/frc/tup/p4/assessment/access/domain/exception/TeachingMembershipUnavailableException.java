package ar.edu.utn.frc.tup.p4.assessment.access.domain.exception;

/**
 * The authoritative course source (T02) could not be reached, so a teaching
 * assignment cannot be confirmed. It is an infrastructure failure and never a
 * permission: the answer is retryable and it is not a denial. The message is
 * the single public one; the upstream detail stays in the cause for the log.
 */
public class TeachingMembershipUnavailableException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param cause the upstream failure
     */
    public TeachingMembershipUnavailableException(Throwable cause) {
        super("The course teaching membership could not be confirmed", cause);
    }
}
