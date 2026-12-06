package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * A student already consumed every repository-name ordinal allowed for one
 * challenge, so no further attempt can receive a readable name.
 */
public class AttemptOrdinalExhaustedException extends RepositoryConflictException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exhaustion failure.
     * @param message explanation that never contains credentials
     */
    public AttemptOrdinalExhaustedException(String message) {
        super(message);
    }
}
