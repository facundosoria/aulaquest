package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Thrown when an {@code offerId} does not resolve to a non-deleted offer within
 * the requested course (nonexistent, foreign-course, or soft-deleted; see D4).
 */
public class CatalogOfferNotFoundException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception with a descriptive error message.
     *
     * @param message explanatory error message
     */
    public CatalogOfferNotFoundException(String message) {
        this(message, Map.of());
    }

    /**
     * Constructs the exception with a descriptive error message and the
     * message params (offerId, courseId).
     *
     * @param message explanatory error message
     * @param messageParams variable data of the message
     */
    public CatalogOfferNotFoundException(String message, Map<String, Object> messageParams) {
        super(HttpStatus.NOT_FOUND, MarketErrorCode.MARKET_OFFER_NOT_FOUND, messageParams, message);
    }
}
