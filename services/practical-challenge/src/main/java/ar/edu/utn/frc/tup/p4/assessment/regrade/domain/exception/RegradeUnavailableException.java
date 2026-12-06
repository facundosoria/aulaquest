package ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception;

/**
 * A re-correction that this deployment cannot run, or whose inputs cannot be read right now (503).
 */
@SuppressWarnings("PMD.CommentSize")
public class RegradeUnavailableException extends RuntimeException {

    @java.io.Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param message the safe, user-facing reason
     */
    public RegradeUnavailableException(String message) {
        super(message);
    }
}
