package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.criteria.spec.FieldIssue;

import java.util.List;

/**
 * A rubric document that cannot be accepted. It carries every problem found, each one located by
 * the path of its field, so the client can mark them all at once.
 */
@SuppressWarnings({"PMD.AvoidFieldNameMatchingMethodName", "PMD.CommentSize"})
public class InvalidRubricDocumentException extends RuntimeException {

    /** Serialization version of the exception. */
    private static final long serialVersionUID = 1L;

    /** Problems found, in document order. */
    private final transient List<FieldIssue> errors;

    /**
     * Creates the exception.
     * @param problems the problems found, at least one
     */
    public InvalidRubricDocumentException(List<FieldIssue> problems) {
        super("The rubric document has " + problems.size() + " problem(s); first: " + problems.get(0).path()
                + " " + problems.get(0).code().wire());
        this.errors = List.copyOf(problems);
    }

    /**
     * Creates the exception for a problem that has a cause.
     * @param problems the problems found, at least one
     * @param cause what made the document unusable
     */
    public InvalidRubricDocumentException(List<FieldIssue> problems, Throwable cause) {
        super("The rubric document has " + problems.size() + " problem(s); first: " + problems.get(0).path()
                + " " + problems.get(0).code().wire(), cause);
        this.errors = List.copyOf(problems);
    }

    /**
     * The problems found.
     * @return an unmodifiable list
     */
    public List<FieldIssue> errors() {
        return errors;
    }
}
