package ar.edu.utn.frc.tup.p4.assessment.review.domain.exception;

/**
 * The independent publication safety review ran and definitively refused a retained grading output.
 *
 * <p>The review identity is deterministic, the stored verdict is reused and the retained output is
 * immutable, so repeating the review is not expected to change the verdict. Callers may stop
 * retrying; transient failures (review unavailable, transport errors) are reported with the plain
 * {@link CodeReviewConflictException}.
 */
// Supresión puntual: contrato de dominio, sin cambiar la conducta.
@SuppressWarnings("PMD.CommentSize")
public class GradingPublicationRejectedException extends CodeReviewConflictException {

    @java.io.Serial
    private static final long serialVersionUID = 1L;

    /** Named violation of the rejection, or null when the review did not name one. */
    private final String violation;

    /**
     * Creates the exception.
     * @param message the safe reason, never model output
     */
    public GradingPublicationRejectedException(String message) {
        this(message, null);
    }

    /**
     * Creates the exception with the violation the review named.
     * @param message the safe reason, never model output
     * @param violationCode bounded violation code, or null
     */
    public GradingPublicationRejectedException(String message, String violationCode) {
        super(message);
        this.violation = violationCode;
    }

    /**
     * Violation the review named, which becomes the correction request of the next attempt.
     * @return a bounded code made of upper case letters and underscores, or null
     */
    public String getViolation() {
        return violation;
    }
}
