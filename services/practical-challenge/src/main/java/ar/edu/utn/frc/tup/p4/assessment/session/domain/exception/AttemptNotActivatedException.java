package ar.edu.utn.frc.tup.p4.assessment.session.domain.exception;

/**
 * Thrown when an operation needs the student workspace of an attempt that is
 * READY but whose authoritative activation has not been applied yet. The data
 * plane stays closed until the Motor activates READY plus the connected desktop;
 * the caller can wait and retry, but nothing was spent.
 */
public class AttemptNotActivatedException extends RuntimeException {

    /** Serial version identifier for the exception serialization. */
    private static final long serialVersionUID = 1L;

    /** Attempt waiting for its activation. */
    private final String attemptId;

    /**
     * Creates the exception for an attempt whose activation is still pending.
     * @param attempt the attempt id
     */
    public AttemptNotActivatedException(String attempt) {
        super("The practical attempt " + attempt + " is waiting for its activation");
        this.attemptId = attempt;
    }

    /**
     * Returns the attempt id.
     * @return the attempt id
     */
    public String getAttemptId() {
        return attemptId;
    }
}
