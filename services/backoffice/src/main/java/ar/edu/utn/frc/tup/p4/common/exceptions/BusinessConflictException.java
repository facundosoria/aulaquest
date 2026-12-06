package ar.edu.utn.frc.tup.p4.common.exceptions;

import org.springframework.http.HttpStatus;

import java.io.Serial;
import java.util.Collections;
import java.util.Map;

/**
 * Thrown when the request conflicts with current resource state (HTTP 409).
 */
public class BusinessConflictException extends BackofficeException {

    /** Serialization version of the exception. */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a clear message for the client.
     *
     * @param message description of the problem
     */
    public BusinessConflictException(String message) {
        super(HttpStatus.CONFLICT, BackofficeErrorCode.CONFLICT, Collections.emptyMap(), message);
    }

    /**
     * Creates the exception with a message and root cause.
     *
     * @param message description of the problem
     * @param cause original failure
     */
    public BusinessConflictException(String message, Throwable cause) {
        super(HttpStatus.CONFLICT, BackofficeErrorCode.CONFLICT, Collections.emptyMap(),
                Collections.emptyList(), message, cause);
    }

    /**
     * Creates the exception with code, params and message.
     *
     * @param errorCode specific conflict error code
     * @param params contextual parameters
     * @param message description of the problem
     */
    public BusinessConflictException(BackofficeErrorCode errorCode, Map<String, Object> params, String message) {
        super(HttpStatus.CONFLICT, errorCode, params, message);
    }

    /**
     * Creates the exception with code, params, message and root cause.
     *
     * @param errorCode specific conflict error code
     * @param params contextual parameters
     * @param message description of the problem
     * @param cause original failure
     */
    public BusinessConflictException(BackofficeErrorCode errorCode, Map<String, Object> params,
                                     String message, Throwable cause) {
        super(HttpStatus.CONFLICT, errorCode, params, Collections.emptyList(), message, cause);
    }
}
