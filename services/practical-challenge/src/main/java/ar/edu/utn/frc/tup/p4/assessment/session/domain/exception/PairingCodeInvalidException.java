package ar.edu.utn.frc.tup.p4.assessment.session.domain.exception;

/**
 * Thrown when a pairing code cannot be exchanged. Unknown, used, expired and
 * replaced codes all get the same answer, so a caller learns nothing about them.
 */
public class PairingCodeInvalidException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** Creates the exception with the single public message. */
    public PairingCodeInvalidException() {
        super("The pairing code is not valid");
    }
}
