package ar.edu.utn.frc.tup.p4.tutor.domain.exception;

/**
 * Thrown when the immutable permission captured for the attempt does not
 * enable the tutor. It is decided before any provider call.
 */
public class TutorDisabledException extends RuntimeException {

    /**
     * Serial version identifier.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with the fixed public message.
     */
    public TutorDisabledException() {
        super("The AI tutor is not enabled for this attempt");
    }
}
