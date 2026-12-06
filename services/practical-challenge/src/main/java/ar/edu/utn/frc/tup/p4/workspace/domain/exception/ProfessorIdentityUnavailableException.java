package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * The professor identity could not be resolved because Users is unavailable,
 * rejected the service token, answered with a malformed payload or returned an
 * identity that does not match the requested professor.
 */
public class ProfessorIdentityUnavailableException extends WorkspaceException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the unavailable-identity failure.
     * @param message safe explanation that never contains identity data
     */
    public ProfessorIdentityUnavailableException(String message) {
        super(message);
    }

    /**
     * Creates the unavailable-identity failure with its internal cause.
     * @param message safe explanation that never contains identity data
     * @param cause underlying transport or decoding failure
     */
    public ProfessorIdentityUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
