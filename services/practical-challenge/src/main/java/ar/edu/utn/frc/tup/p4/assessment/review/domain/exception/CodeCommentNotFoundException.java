package ar.edu.utn.frc.tup.p4.assessment.review.domain.exception;

/**
 * A comment that is not in the caller's draft of the attempt, so it does not exist for the caller.
 */
@SuppressWarnings("PMD.CommentSize")
public class CodeCommentNotFoundException extends RuntimeException {

    @java.io.Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param commentId the comment that was not found
     */
    public CodeCommentNotFoundException(String commentId) {
        super("Code review comment not found: " + commentId);
    }
}
