package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Exception thrown when a catalog offer or item cannot be found
 * by its identifier or has been marked as deleted.
 */
public class OfferNotFoundException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception with a descriptive error message.
     *
     * @param message explanatory error message
     */
    public OfferNotFoundException(String message) {
        this(message, Map.of());
    }

    /**
     * Constructs the exception with a descriptive error message and the
     * message params (offerId, courseId).
     *
     * @param message explanatory error message
     * @param messageParams variable data of the message
     */
    public OfferNotFoundException(String message, Map<String, Object> messageParams) {
        super(HttpStatus.NOT_FOUND, MarketErrorCode.MARKET_OFFER_NOT_FOUND, messageParams, message);
    }
}
