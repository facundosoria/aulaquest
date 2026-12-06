package ar.edu.utn.frc.tup.p4.tutor.domain.exception;

/** Server-owned failure with a safe public message. */
public class TutorServerException extends RuntimeException {
    /** Serialization identity. */
    private static final long serialVersionUID = 1L;

    /** Creates a safe public failure, including when replaying a retained outcome. */
    public TutorServerException() {
        super("The tutor could not respond due to a server error. Please try again later.");
    }
}
