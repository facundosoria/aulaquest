package ar.edu.utn.frc.tup.p4.exceptions;

/**
 * Thrown when an attempt is looked up by id and does not exist.
 */
public class AttemptNotFoundException extends RuntimeException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with the id of the attempt that was not found.
     * @param id the id of the attempt being looked up
     */
    public AttemptNotFoundException(String id) {
        super("Attempt not found: " + id);
    }
}
