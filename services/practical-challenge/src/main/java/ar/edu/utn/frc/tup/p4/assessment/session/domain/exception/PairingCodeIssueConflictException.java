package ar.edu.utn.frc.tup.p4.assessment.session.domain.exception;

/**
 * Thrown when a pairing code could not be stored because concurrent requests kept
 * colliding on a unique value. It is transient: asking again works.
 */
public class PairingCodeIssueConflictException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** Creates the exception with the public message. */
    public PairingCodeIssueConflictException() {
        super("The pairing code could not be issued, try again");
    }
}
