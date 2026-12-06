package ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.FieldIssue;

import java.util.List;

/**
 * A re-correction request that breaks a rule the teacher can fix (400); every field is listed.
 */
@SuppressWarnings("PMD.CommentSize")
public class RegradeValidationException extends RuntimeException {

    @java.io.Serial
    private static final long serialVersionUID = 1L;

    /** The rejected fields. */
    private final transient List<FieldIssue> rejected;

    /**
     * Creates the exception.
     * @param issues the rejected fields, never empty
     */
    public RegradeValidationException(List<FieldIssue> issues) {
        super("The re-correction request is not valid.");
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
