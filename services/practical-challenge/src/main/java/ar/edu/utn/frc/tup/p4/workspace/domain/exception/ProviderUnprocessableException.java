package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * Thrown when the provider answers 422 Unprocessable Entity: it understood the
 * request but refuses to apply it, for instance because the resource it would
 * create already exists. It stays a {@link ProviderClientException}, so every
 * handler of the permanent provider rejections still applies, and lets a
 * caller that can make the operation idempotent tell this case apart.
 */
public class ProviderUnprocessableException extends ProviderClientException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a message.
     * @param message a message that never contains credentials
     */
    public ProviderUnprocessableException(String message) {
        super(message);
    }
}
