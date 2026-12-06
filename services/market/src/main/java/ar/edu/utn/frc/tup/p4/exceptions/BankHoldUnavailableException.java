package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Thrown when the external Banco microservice fails to respond in time or
 * is temporarily unavailable while a coin hold is being requested. Mirrors
 * {@link CourseServiceUnavailableException} (HD1): both transport failure
 * and timeout collapse into this single exception type.
 */
public class BankHoldUnavailableException extends MarketException {

    /**
     * Serial version UID.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Params of every instance: the dependency that did not answer.
     */
    private static final Map<String, Object> DEPENDENCY_PARAMS = params("dependency", "accounting");

    /**
     * Default message indicating temporary unavailability.
     */
    public static final String DEFAULT_MESSAGE =
            "No se pudo confirmar la reserva de monedas en este momento. Por favor, intente nuevamente más tarde.";

    /**
     * Constructs the exception with the default message.
     */
    public BankHoldUnavailableException() {
        super(HttpStatus.SERVICE_UNAVAILABLE, MarketErrorCode.SERVICE_UNAVAILABLE, DEPENDENCY_PARAMS, DEFAULT_MESSAGE);
    }

    /**
     * Constructs the exception with a custom message.
     *
     * @param message descriptive explanation of the failure
     */
    public BankHoldUnavailableException(String message) {
        super(HttpStatus.SERVICE_UNAVAILABLE, MarketErrorCode.SERVICE_UNAVAILABLE, DEPENDENCY_PARAMS, message);
    }

    /**
     * Constructs the exception with the default message and underlying cause.
     *
     * @param cause underlying cause of the failure
     */
    public BankHoldUnavailableException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, MarketErrorCode.SERVICE_UNAVAILABLE, DEPENDENCY_PARAMS, DEFAULT_MESSAGE, cause);
    }

    /**
     * Constructs the exception with a custom message and underlying cause.
     *
     * @param message descriptive explanation of the failure
     * @param cause underlying cause of the failure
     */
    public BankHoldUnavailableException(String message, Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, MarketErrorCode.SERVICE_UNAVAILABLE, DEPENDENCY_PARAMS, message, cause);
    }
}
