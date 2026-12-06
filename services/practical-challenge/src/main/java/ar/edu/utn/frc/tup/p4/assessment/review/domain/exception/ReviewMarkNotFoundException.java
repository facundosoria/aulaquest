package ar.edu.utn.frc.tup.p4.assessment.review.domain.exception;

/**
 * A review mark that does not exist, or does not belong to the attempt in the route.
 */
@SuppressWarnings("PMD.CommentSize")
public class ReviewMarkNotFoundException extends RuntimeException {

    @java.io.Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param markId the mark that was not found
     */
    public ReviewMarkNotFoundException(String markId) {
        super("Review mark not found: " + markId);
    }
}
