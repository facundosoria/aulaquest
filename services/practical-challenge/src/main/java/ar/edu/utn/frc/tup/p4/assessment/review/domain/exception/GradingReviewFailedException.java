package ar.edu.utn.frc.tup.p4.assessment.review.domain.exception;

/**
 * The independent publication safety review ended in a terminal failure of its own operation.
 *
 * <p>The review identity is deterministic and the peer replays the stored receipt of a finished
 * operation, so asking again returns the same failure: waiting for the next pass cannot change it.
 * It is not a verdict on the output (see {@link GradingPublicationRejectedException}); it means no
 * review exists, and a grade is never published without one. Callers should stop retrying and send
 * the work to a teacher. Transient failures (review still running, transport errors) are reported
 * with the plain {@link CodeReviewConflictException}.
 */
@SuppressWarnings("PMD.CommentSize")
public class GradingReviewFailedException extends CodeReviewConflictException {

    @java.io.Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param message the safe reason, never model output
     */
    public GradingReviewFailedException(String message) {
        super(message);
    }
}
