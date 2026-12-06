package ar.edu.utn.frc.tup.p4.common.exceptions;

import org.springframework.http.HttpStatus;

import java.io.Serial;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Thrown when a well-formed request breaks a business rule (HTTP 422).
 */
public class BusinessRuleViolationException extends BackofficeException {

    /** Serialization version of the exception. */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a message.
     *
     * @param message description of the problem
     */
    public BusinessRuleViolationException(String message) {
        super(HttpStatus.UNPROCESSABLE_CONTENT, BackofficeErrorCode.VALIDATION_ERROR,
                Collections.emptyMap(), message);
    }

    /**
     * Creates the exception with code, params and message.
     *
     * @param errorCode specific domain error code
     * @param params contextual parameters
     * @param message description of the problem
     */
    public BusinessRuleViolationException(BackofficeErrorCode errorCode,
                                          Map<String, Object> params, String message) {
        super(HttpStatus.UNPROCESSABLE_CONTENT, errorCode, params, message);
    }

    /**
     * Creates the exception with code, params, errors and message.
     *
     * @param errorCode specific domain error code
     * @param params contextual parameters
     * @param errors per-field validation error list
     * @param message description of the problem
     */
    public BusinessRuleViolationException(BackofficeErrorCode errorCode,
                                          Map<String, Object> params,
                                          List<Map<String, Object>> errors,
                                          String message) {
        super(HttpStatus.UNPROCESSABLE_CONTENT, errorCode, params, errors, message, null);
    }
}
