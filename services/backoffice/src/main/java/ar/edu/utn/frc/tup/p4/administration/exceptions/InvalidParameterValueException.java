package ar.edu.utn.frc.tup.p4.administration.exceptions;

import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import org.springframework.http.HttpStatus;

import java.io.Serial;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Domain exception thrown when a parameter value breaks its business rules.
 */
public class InvalidParameterValueException extends BackofficeException {

    /** Serialization version UID. */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with message and default code.
     *
     * @param message rule the value breaks
     */
    public InvalidParameterValueException(String message) {
        super(HttpStatus.BAD_REQUEST, BackofficeErrorCode.BACKOFFICE_PARAMETER_VALUE_INVALID_FORMAT,
                Collections.emptyMap(), message);
    }

    /**
     * Creates the exception from the error that revealed it.
     *
     * @param message rule the value breaks
     * @param cause error that revealed it
     */
    public InvalidParameterValueException(String message, Throwable cause) {
        super(HttpStatus.BAD_REQUEST, BackofficeErrorCode.BACKOFFICE_PARAMETER_VALUE_INVALID_FORMAT,
                Collections.emptyMap(), message, cause);
    }

    /**
     * Creates the exception with code, params and message.
     *
     * @param errorCode specific parameter validation code
     * @param params key-value validation parameters
     * @param message rule the value breaks
     */
    public InvalidParameterValueException(BackofficeErrorCode errorCode,
                                          Map<String, Object> params, String message) {
        super(HttpStatus.BAD_REQUEST, errorCode, params, message);
    }

    /**
     * Creates the exception with code, params, errors and message.
     *
     * @param errorCode specific parameter validation code
     * @param params key-value validation parameters
     * @param errors per-field validation error list
     * @param message rule the value breaks
     */
    public InvalidParameterValueException(BackofficeErrorCode errorCode,
                                          Map<String, Object> params,
                                          List<Map<String, Object>> errors,
                                          String message) {
        super(HttpStatus.BAD_REQUEST, errorCode, params, errors, message, null);
    }
}
