package ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception;

/**
 * A re-correction id that is not part of the attempt (404). It is the same answer as an unknown id,
 * so foreign ids are not revealed.
 */
@SuppressWarnings("PMD.CommentSize")
public class RegradeNotFoundException extends RuntimeException {

    @java.io.Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param regradeId the id that was not found
     */
    public RegradeNotFoundException(String regradeId) {
        super("The re-correction " + regradeId + " was not found.");
    }
}
