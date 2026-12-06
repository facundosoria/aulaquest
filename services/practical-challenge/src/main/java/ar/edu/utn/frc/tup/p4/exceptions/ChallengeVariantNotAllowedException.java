package ar.edu.utn.frc.tup.p4.exceptions;

/**
 * Thrown when a variant is requested for a challenge that cannot have one: a
 * row that is itself a variant, or a Sokoban challenge. It is raised before
 * any repository is created.
 */
public class ChallengeVariantNotAllowedException extends RuntimeException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with the reason the variant is not allowed.
     * @param message the English reason, safe to return to the caller
     */
    public ChallengeVariantNotAllowedException(String message) {
        super(message);
    }
}
