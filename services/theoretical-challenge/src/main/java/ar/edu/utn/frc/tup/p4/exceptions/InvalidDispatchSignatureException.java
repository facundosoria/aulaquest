package ar.edu.utn.frc.tup.p4.exceptions;

/**
 * Thrown when the {@code X-Firma-Despacho} header is absent or fails verification.
 *
 * <p>CI-77 - the gateway headers only tell us <em>who claims</em> to be calling,
 * not that the request actually came through the gateway. For the closure dispatch
 * (HU16) a cryptographic proof is required in addition to the identity headers.
 * This exception signals that proof is missing or invalid, and the controller
 * maps it to HTTP 403.</p>
 */
public class InvalidDispatchSignatureException extends RuntimeException {

    /** Serial version UID for serialization. */
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception with an explanatory message.
     *
     * @param message reason the signature was rejected
     */
    public InvalidDispatchSignatureException(final String message) {
        super(message);
    }

}
