package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Thrown when Banco does not know the given {@code holdId} while querying a
 * coin hold's status. Distinct from {@link BankHoldUnavailableException}:
 * not-found is definitive (the hold does not exist on Banco's side), while
 * unavailability is transient (Banco failed to answer). Mirrors
 * {@link OrderNotFoundException}: a single message constructor, no
 * underlying cause to wrap.
 */
public class BankHoldNotFoundException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Params of every instance: the dependency that did not answer.
     */
    private static final Map<String, Object> DEPENDENCY_PARAMS = params("dependency", "accounting");

    /**
     * Constructs the exception with a descriptive error message.
     *
     * @param message explanatory error message
     */
    public BankHoldNotFoundException(String message) {
        super(HttpStatus.SERVICE_UNAVAILABLE, MarketErrorCode.SERVICE_UNAVAILABLE, DEPENDENCY_PARAMS, message);
    }

    /**
     * Constructs the exception with a descriptive error message and cause.
     *
     * @param message explanatory error message
     * @param cause underlying cause
     */
    public BankHoldNotFoundException(String message, Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, MarketErrorCode.SERVICE_UNAVAILABLE, DEPENDENCY_PARAMS, message, cause);
    }
}
