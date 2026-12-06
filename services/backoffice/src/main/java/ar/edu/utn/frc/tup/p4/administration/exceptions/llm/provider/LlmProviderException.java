package ar.edu.utn.frc.tup.p4.administration.exceptions.llm.provider;

import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import org.springframework.http.HttpStatus;

import java.io.Serial;
import java.util.Map;

/**
 * Exception thrown when an LLM provider operation or its upstream call fails.
 */
public class LlmProviderException extends BackofficeException {

    /** Serialization version UID. */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates an exception with the given HTTP status and message.
     *
     * @param status  HTTP status code
     * @param message actionable error message
     */
    public LlmProviderException(HttpStatus status, String message) {
        super(status, message);
    }

    /**
     * Creates an exception with status, message and underlying cause.
     *
     * @param status  HTTP status code
     * @param message actionable error message
     * @param cause   original exception cause
     */
    public LlmProviderException(HttpStatus status, String message, Throwable cause) {
        super(status, message, cause);
    }

    /**
     * Creates an exception with status, code, params and message.
     *
     * @param status  HTTP status code
     * @param errorCode specific LLM error code
     * @param params contextual parameters
     * @param message actionable error message
     */
    public LlmProviderException(HttpStatus status, BackofficeErrorCode errorCode,
                               Map<String, Object> params, String message) {
        super(status, errorCode, params, message);
    }
}
