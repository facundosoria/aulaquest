package ar.edu.utn.frc.tup.p4.assessment.robotskin.application;

/** The Roadmap or the Market could not answer; the skin is never guessed in that case. */
@SuppressWarnings("PMD.CommentSize")
public class RobotSkinUnavailableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param message what could not be done
     * @param cause the failure behind it, may be null
     */
    public RobotSkinUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
