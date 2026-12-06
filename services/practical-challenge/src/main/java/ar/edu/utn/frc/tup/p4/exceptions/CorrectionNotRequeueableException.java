package ar.edu.utn.frc.tup.p4.exceptions;

/**
 * Thrown when a teacher asks to put a correction back in the retry queue and the correction is not
 * one the sandbox failed to answer (an {@code ERROR} with the {@code RETRY_EXHAUSTED} reason).
 */
@SuppressWarnings("PMD.CommentSize")
public class CorrectionNotRequeueableException extends RuntimeException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with the state that made the request impossible.
     * @param correctionId the id of the correction that was asked for
     * @param status the status the correction has
     * @param reason the reason stored with the status, or null if it has none
     */
    public CorrectionNotRequeueableException(String correctionId, String status, String reason) {
        super("Correction " + correctionId + " cannot be requeued: it is " + status
                + (reason == null ? "" : " (" + reason + ")")
                + ", and only an ERROR with reason RETRY_EXHAUSTED can be put back in the queue");
    }
}
