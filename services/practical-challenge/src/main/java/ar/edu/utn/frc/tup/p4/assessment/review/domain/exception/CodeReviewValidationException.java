package ar.edu.utn.frc.tup.p4.assessment.review.domain.exception;

import java.util.List;

/**
 * A code comment that breaks a rule the professor can fix; every broken field is listed.
 */
@SuppressWarnings("PMD.CommentSize")
public class CodeReviewValidationException extends RuntimeException {

    @java.io.Serial
    private static final long serialVersionUID = 1L;

    /** The rejected fields. */
    private final transient List<FieldIssue> rejected;

    /**
     * Creates the exception.
     * @param issues the rejected fields, never empty
     */
    public CodeReviewValidationException(List<FieldIssue> issues) {
        super("The code review comment is not valid.");
        this.rejected = List.copyOf(issues);
    }

    /**
     * Lists the rejected fields.
     * @return the issues
     */
    public List<FieldIssue> issues() {
        return rejected;
    }
}
