package ar.edu.utn.frc.tup.p4.common.exceptions;

import org.springframework.http.HttpStatus;

import java.io.Serial;
import java.util.Collections;
import java.util.Map;

/**
 * Thrown when the requested resource does not exist (HTTP 404).
 */
public class ResourceNotFoundException extends BackofficeException {

    /** Serialization version of the exception. */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a clear message for the client.
     *
     * @param message description of the problem
     */
    public ResourceNotFoundException(String message) {
        super(HttpStatus.NOT_FOUND, BackofficeErrorCode.NOT_FOUND, Collections.emptyMap(), message);
    }

    /**
     * Creates the exception with code, params and message.
     *
     * @param errorCode specific not found code
     * @param params contextual parameters
     * @param message description of the problem
     */
    public ResourceNotFoundException(BackofficeErrorCode errorCode, Map<String, Object> params, String message) {
        super(HttpStatus.NOT_FOUND, errorCode, params, message);
    }
}
