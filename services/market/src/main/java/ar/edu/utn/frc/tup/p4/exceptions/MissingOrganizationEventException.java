package ar.edu.utn.frc.tup.p4.exceptions;

/**
 * Thrown when a tenant event has no {@code organization_id}. It remains retryable
 * so the configured bounded retries run before the listener sends it to the DLT.
 */
public class MissingOrganizationEventException extends RuntimeException {

    /**
     * Serial version UID.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception with a descriptive message.
     *
     * @param message why the event cannot be processed
     */
    public MissingOrganizationEventException(String message) {
        super(message);
    }
}
