package ar.edu.utn.frc.tup.p4.shared.error;

/** Raised when a destination service token cannot be obtained. */
public class ServiceTokenUnavailableException extends RuntimeException {

    /** Serialization identifier. */
    private static final long serialVersionUID = 1L;

    /** Creates an exception without exposing credentials or token contents.
     * @param message safe error message
     */
    public ServiceTokenUnavailableException(String message) {
        super(message);
    }

    /** Creates an exception without exposing credentials or token contents.
     * @param message safe error message
     * @param cause underlying token request failure
     */
    public ServiceTokenUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
