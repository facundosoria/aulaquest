package ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception;

/**
 * Thrown when the attempt does not exist. It is a 404, distinct from the 403 of a
 * caller that may not read evidence (TML-021, DSH-007).
 */
public class EvidenceAttemptNotFoundException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param attemptId the attempt that does not exist
     */
    public EvidenceAttemptNotFoundException(String attemptId) {
        super("The attempt " + attemptId + " does not exist");
    }
}
