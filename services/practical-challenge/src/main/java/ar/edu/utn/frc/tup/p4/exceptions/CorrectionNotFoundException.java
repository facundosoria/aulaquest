package ar.edu.utn.frc.tup.p4.exceptions;

/**
 * Thrown when the correction of an attempt is read and the attempt has none yet.
 */
public class CorrectionNotFoundException extends RuntimeException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with the id of the attempt that has no correction.
     * @param attemptId the id of the attempt being looked up
     */
    public CorrectionNotFoundException(String attemptId) {
        super("Correction not found for attempt: " + attemptId);
    }
}
