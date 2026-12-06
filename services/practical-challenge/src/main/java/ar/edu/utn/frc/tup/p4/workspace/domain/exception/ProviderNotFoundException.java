package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * Thrown when the provider answers {@code 404}: the requested resource (a
 * repository, a reference, a commit or a blob) does not exist. It is a client
 * side error, so it extends {@link ProviderClientException} and keeps the same
 * handling, while giving the callers that probe a resource right after it is
 * created a precise type to retry on.
 */
public class ProviderNotFoundException extends ProviderClientException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a message.
     * @param message a message that never contains credentials
     */
    public ProviderNotFoundException(String message) {
        super(message);
    }
}
