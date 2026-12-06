package ar.edu.utn.frc.tup.p4.shared.error;

/** A challenge event whose contents cannot become valid on redelivery. */
public class UnprocessableChallengeEventException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    /** Creates a permanent event failure.
     * @param message reason the event cannot be applied
     */
    public UnprocessableChallengeEventException(String message) {
        super(message);
    }

    /** Creates a permanent event failure with its original cause.
     * @param message reason the event cannot be applied
     * @param cause original failure
     */
    public UnprocessableChallengeEventException(String message, Throwable cause) {
        super(message, cause);
    }
}
