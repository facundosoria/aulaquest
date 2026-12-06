package ar.edu.utn.frc.tup.p4.shared.error;

/** The requested course cohort does not exist in the requester's organization. */
public class CourseNotFoundException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception for a course the requester cannot see.
     *
     * @param message human-readable detail of the lookup
     */
    public CourseNotFoundException(String message) {
        super(message);
    }
}
