package ar.edu.utn.frc.tup.p4.shared.error;

/**
 * A content event failed for a reason that may clear on redelivery.
 * Its redelivery is bounded and it is then parked, so a first-content
 * event that keeps failing cannot hold back its partition.
 */
public class RetryableContentEventException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Wraps the failure of a content event.
     * @param cause original failure
     */
    public RetryableContentEventException(Throwable cause) {
        super("Content event could not be processed", cause);
    }
}
