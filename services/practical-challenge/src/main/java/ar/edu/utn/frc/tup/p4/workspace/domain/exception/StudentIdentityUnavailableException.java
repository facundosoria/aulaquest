package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * A student's real Users/GitHub identity is unavailable, so identity-sensitive
 * work fails closed.
 */
public class StudentIdentityUnavailableException extends WorkspaceException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the identity-resolution failure.
     * @param message explanation of the unavailable identity
     */
    public StudentIdentityUnavailableException(String message) {
        super(message);
    }

    /**
     * Creates the identity-resolution failure with its internal cause.
     * @param message safe explanation of the unavailable identity
     * @param cause underlying provider failure
     */
    public StudentIdentityUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
