package ar.edu.utn.frc.tup.p4.exceptions;

/**
 * Thrown when a practical challenge is looked up by id and does not exist.
 */
public class PracticalChallengeNotFoundException extends RuntimeException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with the id of the challenge that was not found.
     * @param id the id of the challenge being looked up
     */
    public PracticalChallengeNotFoundException(String id) {
        super("Practical challenge not found: " + id);
    }
}
