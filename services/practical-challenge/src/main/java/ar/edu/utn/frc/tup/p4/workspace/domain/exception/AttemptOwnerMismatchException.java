package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * Thrown when the caller of a save or a submission is not the owner of the
 * attempt, so the student identity used to name the repository does not match.
 */
public class AttemptOwnerMismatchException extends WorkspaceException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a message.
     * @param message a message that never contains credentials
     */
    public AttemptOwnerMismatchException(String message) {
        super(message);
    }
}
