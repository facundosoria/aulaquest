package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Thrown when a service token cannot be obtained: blank client secret,
 * unusable token endpoint answer, token endpoint failure or timeout
 * (US-5202 T02). Messages never contain the secret or the token.
 */
public class ServiceTokenUnavailableException extends MarketException {

    /**
     * Serial version UID.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Params of every instance: the dependency that did not answer.
     */
    private static final Map<String, Object> DEPENDENCY_PARAMS = params("dependency", "identity");

    /**
     * Constructs the exception with a message.
     *
     * @param message descriptive explanation of the failure, free of
     *                secrets and tokens
     */
    public ServiceTokenUnavailableException(String message) {
        super(HttpStatus.SERVICE_UNAVAILABLE, MarketErrorCode.SERVICE_UNAVAILABLE, DEPENDENCY_PARAMS, message);
    }

    /**
     * Constructs the exception with a message and the underlying cause.
     *
     * @param message descriptive explanation of the failure, free of
     *                secrets and tokens
     * @param cause underlying cause of the failure
     */
    public ServiceTokenUnavailableException(String message, Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, MarketErrorCode.SERVICE_UNAVAILABLE, DEPENDENCY_PARAMS, message, cause);
    }
}
