package ar.edu.utn.frc.tup.p4.assessment.session.domain.exception;

/**
 * Thrown when an attempt does not exist or is not the caller's. Both cases carry
 * the same message, so attempt ids cannot be probed.
 */
public class AssessmentAccessDeniedException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** Creates the exception with the single public message. */
    public AssessmentAccessDeniedException() {
        super("The attempt is not available to the caller");
    }
}
