package ar.edu.utn.frc.tup.p4.assessment.session.domain.exception;

/**
 * Thrown when the repository of the attempt is not eligible for the assessment
 * environment (SES-013).
 */
public class EnvironmentNotEligibleException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** Creates the exception with the public message. */
    public EnvironmentNotEligibleException() {
        super("The environment is not enabled for this attempt");
    }
}
