package ar.edu.utn.frc.tup.p4.exceptions;

/**
 * Thrown when the authoring context of a challenge cannot be read from
 * Motor: the challenge is unknown to Motor, Motor cannot be reached, or the
 * integration is not configured in this environment. The import of the
 * challenge cannot proceed.
 */
public class MotorAuthoringContextUnavailableException extends RuntimeException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception describing which context was unavailable.
     * @param message the detail of the failure
     */
    public MotorAuthoringContextUnavailableException(String message) {
        super(message);
    }
}
