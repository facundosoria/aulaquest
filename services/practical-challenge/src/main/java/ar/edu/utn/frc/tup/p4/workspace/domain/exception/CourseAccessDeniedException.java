package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * A course-scoped read was asked for a course the caller does not teach. It
 * carries a single public message, so course ids cannot be probed.
 */
public class CourseAccessDeniedException extends WorkspaceException {

    /**
     * Serialization version of the exception.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with the single public message.
     */
    public CourseAccessDeniedException() {
        super("The course is not available to the caller");
    }
}
