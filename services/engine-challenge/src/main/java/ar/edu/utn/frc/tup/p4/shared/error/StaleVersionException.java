package ar.edu.utn.frc.tup.p4.shared.error;

/**
 * The edit was made against a version that is no longer current: someone else
 * edited the challenge in between (G09-HU06, section 3.5).
 */
public class StaleVersionException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with the conflict detail.
     *
     * @param message human-readable conflict detail
     */
    public StaleVersionException(String message) {
        super(message);
    }

    /**
     * Creates the exception preserving the original cause (e.g. a unique
     * version constraint violation).
     *
     * @param message human-readable conflict detail
     * @param cause original exception
     */
    public StaleVersionException(String message, Throwable cause) {
        super(message, cause);
    }
}
