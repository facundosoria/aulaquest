package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import org.springframework.http.HttpStatus;

import java.io.Serial;
import java.util.Collections;
import java.util.Map;

/**
 * Thrown when a dynamic report definition breaks the allow-list rules (HTTP 400).
 */
public class InvalidReportDefinitionException extends BackofficeException {

    /** Serialization version of the exception. */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with message and default code.
     *
     * @param message description of the problem
     */
    public InvalidReportDefinitionException(String message) {
        super(HttpStatus.BAD_REQUEST, BackofficeErrorCode.BAD_REQUEST, Collections.emptyMap(), message);
    }

    /**
     * Creates the exception with code, params and message.
     *
     * @param errorCode specific report definition code
     * @param params contextual parameters
     * @param message description of the problem
     */
    public InvalidReportDefinitionException(BackofficeErrorCode errorCode,
                                           Map<String, Object> params, String message) {
        super(HttpStatus.BAD_REQUEST, errorCode, params, message);
    }
}
