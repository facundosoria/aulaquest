package ar.edu.utn.frc.tup.p4.exceptions;

import lombok.Getter;
import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Thrown when a {@code PATCH} edit request violates a service-side business
 * rule that Bean Validation cannot check (e.g. the stock floor against
 * {@code unitsSold}). Carries the offending field name so its handler
 * emits the same {@code errors[]} shape as an ordinary field constraint
 * violation (D5). Each cause has its own code (US-9515); the type slug
 * stays {@code offer-update-not-allowed}.
 */
@Getter
public class OfferUpdateNotAllowedException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Name of the field that violated the rule.
     */
    private final String field;

    /**
     * Constructs the stock-floor violation (400), the original cause of
     * this exception.
     *
     * @param fieldName name of the field that violated the rule
     * @param message explanatory error message
     */
    public OfferUpdateNotAllowedException(String fieldName, String message) {
        this(HttpStatus.BAD_REQUEST, MarketErrorCode.MARKET_STOCK_BELOW_COMMITTED, Map.of(), fieldName, message);
    }

    /**
     * Constructs a coded edit-rule violation.
     *
     * @param httpStatus HTTP status of the problem
     * @param code stable code of the cause
     * @param messageParams variable data of the message
     * @param fieldName name of the field that violated the rule
     * @param message explanatory error message
     */
    public OfferUpdateNotAllowedException(HttpStatus httpStatus, MarketErrorCode code,
                                          Map<String, Object> messageParams, String fieldName, String message) {
        super(httpStatus, code, messageParams, message);
        this.field = fieldName;
    }
}
