package ar.edu.utn.frc.tup.p4.administration.exceptions.llm.calibration;

import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import org.springframework.http.HttpStatus;

import java.io.Serial;
import java.util.Map;

/**
 * Exception of LLM calibration operations or upstream communication.
 */
public class LlmCalibrationException extends BackofficeException {

    /** Serialization version UID. */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates an exception with the given HTTP status and message.
     *
     * @param status the HTTP status code.
     * @param message the actionable error message.
     */
    public LlmCalibrationException(HttpStatus status, String message) {
        super(status, message);
    }

    /**
     * Creates an exception with status, message and underlying cause.
     *
     * @param status the HTTP status code.
     * @param message the actionable error message.
     * @param cause the original exception cause.
     */
    public LlmCalibrationException(HttpStatus status, String message, Throwable cause) {
        super(status, message, cause);
    }

    /**
     * Creates an exception with status, code, params and message.
     *
     * @param status the HTTP status code.
     * @param errorCode specific LLM error code.
     * @param params contextual parameters.
     * @param message the actionable error message.
     */
    public LlmCalibrationException(HttpStatus status, BackofficeErrorCode errorCode,
                                  Map<String, Object> params, String message) {
        super(status, errorCode, params, message);
    }
}
