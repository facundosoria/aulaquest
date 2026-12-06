package ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception;

/**
 * Thrown when the assessment environment is off and the attempt is not pinned in
 * environment mode (TML-026). The client must treat it as temporary and retry.
 */
public class AttemptEnvironmentDisabledException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** Creates the exception with the single public message. */
    public AttemptEnvironmentDisabledException() {
        super("The assessment environment is disabled for this attempt");
    }
}
