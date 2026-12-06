package ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception;

/**
 * Thrown when an evidence event does not belong to the attempt being read (TML-022). It is
 * a 404, distinct from the 403 of a caller that may not read evidence (TML-021).
 */
@SuppressWarnings("PMD.CommentSize")
public class EvidenceEventNotFoundException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param eventId the event that is not part of the attempt
     */
    public EvidenceEventNotFoundException(String eventId) {
        super("The event " + eventId + " is not part of the attempt");
    }
}
