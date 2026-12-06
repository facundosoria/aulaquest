package ar.edu.utn.frc.tup.p4.assessment.session.domain.exception;

/**
 * Thrown when a container-facing route is called while {@code app.assessment.enabled} is
 * off. The answer is retryable: a client keeps its token and tries again later.
 */
@SuppressWarnings("PMD.CommentSize")
public class AssessmentDisabledException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** Creates the exception with the public message. */
    public AssessmentDisabledException() {
        super("The assessment environment is not enabled");
    }
}
