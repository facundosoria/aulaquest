package ar.edu.utn.frc.tup.p4.assessment.session.domain.exception;

/**
 * Thrown when a rule of the module is implemented but its configuration is missing or
 * invalid, so the module fails closed instead of inventing a value. It is an
 * {@link AssessmentUnavailableException}, so the exchange answers 503 with the reason.
 */
@SuppressWarnings("PMD.CommentSize")
public class AssessmentMisconfiguredException extends AssessmentUnavailableException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param setting the configuration property that is wrong
     * @param problem what is wrong with it
     */
    public AssessmentMisconfiguredException(String setting, String problem) {
        this(setting, problem, null);
    }

    /**
     * Creates the exception while retaining a configuration binding failure.
     * @param setting the configuration property that is wrong
     * @param problem what is wrong with it
     * @param cause underlying configuration failure
     */
    public AssessmentMisconfiguredException(String setting, String problem, Throwable cause) {
        super("The assessment environment is not available: " + setting + " " + problem, cause);
    }
}
