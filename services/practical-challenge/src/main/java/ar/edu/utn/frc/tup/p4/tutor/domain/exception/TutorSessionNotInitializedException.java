package ar.edu.utn.frc.tup.p4.tutor.domain.exception;

/**
 * Thrown when an attempt has no tutor conversation associated yet.
 */
public class TutorSessionNotInitializedException extends RuntimeException {

    /**
     * Serial version identifier.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception for an attempt.
     * @param attemptId the attempt without a tutor session
     */
    public TutorSessionNotInitializedException(String attemptId) {
        super("The attempt " + attemptId + " does not have an initialized tutor session");
    }
}
