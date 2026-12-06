package ar.edu.utn.frc.tup.p4.shared.error;

/** Raised when a required Courses operation is unavailable. */
public class CourseServiceUnavailableException extends RuntimeException {

    /** Serialization identifier. */
    private static final long serialVersionUID = 1L;

    /** Creates an unavailable error for an unconfigured integration. */
    public CourseServiceUnavailableException() {
        super("Courses service is unavailable");
    }

    /**
     * Creates an unavailable error caused by a downstream failure.
     *
     * @param cause downstream client failure
     */
    public CourseServiceUnavailableException(Throwable cause) {
        super("Courses service is unavailable", cause);
    }
}
