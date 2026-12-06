package ar.edu.utn.frc.tup.p4.assessment.session.domain.exception;

/**
 * Thrown when the attempt was already submitted or its deadline has passed.
 */
public class AttemptNotActiveException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** Creates the exception with the public message. */
    public AttemptNotActiveException() {
        super("The attempt is not in progress");
    }
}
