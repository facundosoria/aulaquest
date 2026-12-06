package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Thrown when a resolved {@code CourseCatalogOfferEntity} belongs to the
 * requested course, is active, but its publication lifetime has expired
 * (its {@code publicationExpiresAt} is at or before the current instant).
 */
public class CatalogOfferExpiredException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception with a descriptive error message.
     *
     * @param message explanatory error message
     */
    public CatalogOfferExpiredException(String message) {
        this(message, Map.of());
    }

    /**
     * Constructs the exception with a descriptive error message and the
     * message params (offerId).
     *
     * @param message explanatory error message
     * @param messageParams variable data of the message
     */
    public CatalogOfferExpiredException(String message, Map<String, Object> messageParams) {
        super(HttpStatus.CONFLICT, MarketErrorCode.MARKET_OFFER_EXPIRED, messageParams, message);
    }
}
