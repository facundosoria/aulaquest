package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Exception thrown when a catalog offer exists but is currently deactivated
 * and cannot be consulted or selected by a student (US-096 / US-098 CA3).
 */
public class OfferNotAvailableException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception with a descriptive error message.
     *
     * @param message explanatory error message
     */
    public OfferNotAvailableException(String message) {
        this(message, Map.of());
    }

    /**
     * Constructs the exception with a descriptive error message and the
     * message params (offerId).
     *
     * @param message explanatory error message
     * @param messageParams variable data of the message
     */
    public OfferNotAvailableException(String message, Map<String, Object> messageParams) {
        super(HttpStatus.NOT_FOUND, MarketErrorCode.MARKET_OFFER_NOT_AVAILABLE, messageParams, message);
    }
}
