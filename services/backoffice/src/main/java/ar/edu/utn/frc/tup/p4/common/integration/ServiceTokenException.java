package ar.edu.utn.frc.tup.p4.common.integration;

import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import org.springframework.http.HttpStatus;

/**
 * Raised when the Backoffice cannot obtain its own service token: 502 when
 * the identity service refuses it, 503 when it cannot be reached.
 */
public class ServiceTokenException extends BackofficeException {

    /** Serialization version UID. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with its status, message and cause.
     *
     * @param status HTTP status returned to the Backoffice caller
     * @param message actionable message, never containing secrets
     * @param cause original failure, may be null
     */
    public ServiceTokenException(HttpStatus status, String message, Throwable cause) {
        super(status, message, cause);
    }
}
