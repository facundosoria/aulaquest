package ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception;

/**
 * The course service could not say whether the cohort of an attempt is closed. A grade is never
 * adjusted on a guess, so the caller can try again later.
 */
@SuppressWarnings("PMD.CommentSize")
public class CourseCohortUnavailableException extends RuntimeException {

    @java.io.Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param cause the client failure
     */
    public CourseCohortUnavailableException(Throwable cause) {
        super("The state of the course could not be confirmed", cause);
    }
}
