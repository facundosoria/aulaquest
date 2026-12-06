package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Thrown when the external Course microservice fails to respond in time
 * or is temporarily unavailable during enrollment verification.
 */
public class CourseServiceUnavailableException extends MarketException {

    /**
     * Serial version UID.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Params of every instance: the dependency that did not answer.
     */
    private static final Map<String, Object> DEPENDENCY_PARAMS = params("dependency", "courses");

    /**
     * Default message indicating temporary unavailability.
     */
    public static final String DEFAULT_MESSAGE =
            "No se pudo verificar la matrícula en este momento. Por favor, intente nuevamente más tarde.";

    /**
     * Constructs the exception with the default message.
     */
    public CourseServiceUnavailableException() {
        super(HttpStatus.SERVICE_UNAVAILABLE, MarketErrorCode.SERVICE_UNAVAILABLE, DEPENDENCY_PARAMS, DEFAULT_MESSAGE);
    }

    /**
     * Constructs the exception with a custom message.
     *
     * @param message descriptive explanation of the failure
     */
    public CourseServiceUnavailableException(String message) {
        super(HttpStatus.SERVICE_UNAVAILABLE, MarketErrorCode.SERVICE_UNAVAILABLE, DEPENDENCY_PARAMS, message);
    }

    /**
     * Constructs the exception with the default message and underlying cause.
     *
     * @param cause underlying cause of the failure
     */
    public CourseServiceUnavailableException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, MarketErrorCode.SERVICE_UNAVAILABLE, DEPENDENCY_PARAMS, DEFAULT_MESSAGE, cause);
    }

    /**
     * Constructs the exception with a custom message and underlying cause.
     *
     * @param message descriptive explanation of the failure
     * @param cause underlying cause of the failure
     */
    public CourseServiceUnavailableException(String message, Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, MarketErrorCode.SERVICE_UNAVAILABLE, DEPENDENCY_PARAMS, message, cause);
    }
}
