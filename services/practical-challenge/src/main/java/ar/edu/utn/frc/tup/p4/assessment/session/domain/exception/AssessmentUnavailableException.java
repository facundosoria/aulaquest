package ar.edu.utn.frc.tup.p4.assessment.session.domain.exception;

/**
 * Thrown when a rule the module depends on has no real implementation yet (the
 * eligibility of HU-24 or the attempt deadline of T03) and its mock is off, so the
 * module cannot answer safely.
 */
@SuppressWarnings("PMD.CommentSize")
public class AssessmentUnavailableException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param pendingRule the rule that is not available yet
     */
    public AssessmentUnavailableException(String pendingRule) {
        this("The assessment environment is not available yet: " + pendingRule + " is not implemented", null);
    }

    /**
     * Creates the exception with its own message, for the subclasses that explain why a
     * rule that does exist cannot answer (for example, a setting that is missing).
     * @param message the full message
     * @param cause the underlying cause, or {@code null} when there is none
     */
    protected AssessmentUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }

    /**
     * Gives an exception with its own full message, for a rule that exists but is closed on
     * purpose (for example, eligibility while GIT-013 is pending).
     * @param message the full message
     * @return the exception
     */
    public static AssessmentUnavailableException because(String message) {
        return new AssessmentUnavailableException(message, null);
    }

    /**
     * Gives an exception with its own full message and preserves its underlying cause.
     * @param message the full message
     * @param cause the underlying cause
     * @return the exception
     */
    public static AssessmentUnavailableException because(String message, Throwable cause) {
        return new AssessmentUnavailableException(message, cause);
    }
}
