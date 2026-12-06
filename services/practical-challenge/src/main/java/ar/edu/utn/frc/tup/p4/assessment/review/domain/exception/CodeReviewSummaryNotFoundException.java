package ar.edu.utn.frc.tup.p4.assessment.review.domain.exception;

/**
 * A summary that does not exist, was logically deleted, or belongs to another author.
 */
@SuppressWarnings("PMD.CommentSize")
public class CodeReviewSummaryNotFoundException extends RuntimeException {

    @java.io.Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param summaryId the summary identifier that was not found
     */
    public CodeReviewSummaryNotFoundException(String summaryId) {
        super("Code review summary not found: " + summaryId);
    }
}
