package ar.edu.utn.frc.tup.p4.exceptions;

/**
 * Thrown when a bulk grade recalculation, or one of its attempts, does not exist.
 */
public class GradingRecalculationNotFoundException extends RuntimeException {

    /** Serial version identifier for the exception serialization. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param message which recalculation or attempt was not found
     */
    public GradingRecalculationNotFoundException(String message) {
        super(message);
    }
}
