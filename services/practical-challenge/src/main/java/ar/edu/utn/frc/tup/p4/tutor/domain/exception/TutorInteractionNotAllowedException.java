package ar.edu.utn.frc.tup.p4.tutor.domain.exception;

/**
 * Thrown when an attempt can no longer interact with the tutor.
 */
public class TutorInteractionNotAllowedException extends RuntimeException {

    /**
     * Serial version identifier.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a safe public message.
     * @param message the reason the interaction is not allowed
     */
    public TutorInteractionNotAllowedException(String message) {
        super(message);
    }
}
