package ar.edu.utn.frc.tup.p4.exceptions;

/**
 * Thrown when Motor holds an authoring context for a challenge but it must
 * not be imported: it belongs to another professor or it is not a practical
 * challenge.
 */
public class MotorAuthoringContextRejectedException extends RuntimeException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception describing why the context was rejected.
     * @param message the detail of the rejection
     */
    public MotorAuthoringContextRejectedException(String message) {
        super(message);
    }
}
