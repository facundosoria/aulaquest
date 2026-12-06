package ar.edu.utn.frc.tup.p4.sokoban.exceptions;

/**
 * A business failure of the Sokoban subsystem, translated to Problem Details by
 * {@link SokobanExceptionHandler}.
 */
public class SokobanException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Which failure this is. */
    private final SokobanError error;

    /**
     * Creates the exception.
     * @param failure the failure kind
     * @param message the detail shown to the caller
     */
    public SokobanException(SokobanError failure, String message) {
        super(message);
        this.error = failure;
    }

    /**
     * Creates the exception keeping the failure that caused it.
     * @param failure the failure kind
     * @param message the detail shown to the caller
     * @param cause the underlying failure
     */
    public SokobanException(SokobanError failure, String message, Throwable cause) {
        super(message, cause);
        this.error = failure;
    }

    /**
     * Returns the failure kind.
     * @return the failure kind
     */
    public SokobanError getError() {
        return error;
    }
}
