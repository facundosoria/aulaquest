package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Thrown when Accounting cannot be queried in time, or answers with an
 * error, while Mercado reads a student's lives before a life purchase
 * (US-6268). The purchase is refused rather than risking a charge for lives
 * Accounting would not credit.
 */
public class AccountingServiceUnavailableException extends MarketException {

    /**
     * Serial version UID.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Params of every instance: the dependency that did not answer.
     */
    private static final Map<String, Object> DEPENDENCY_PARAMS = params("dependency", "accounting");

    /**
     * Default student-facing message.
     */
    public static final String DEFAULT_MESSAGE =
            "No se pudieron verificar tus vidas en este momento. Por favor, intentá nuevamente más tarde.";

    /**
     * Constructs the exception with the default message.
     */
    public AccountingServiceUnavailableException() {
        super(HttpStatus.SERVICE_UNAVAILABLE, MarketErrorCode.SERVICE_UNAVAILABLE, DEPENDENCY_PARAMS, DEFAULT_MESSAGE);
    }

    /**
     * Constructs the exception with the default message and its cause.
     *
     * @param cause underlying cause of the failure
     */
    public AccountingServiceUnavailableException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, MarketErrorCode.SERVICE_UNAVAILABLE, DEPENDENCY_PARAMS, DEFAULT_MESSAGE, cause);
    }
}
