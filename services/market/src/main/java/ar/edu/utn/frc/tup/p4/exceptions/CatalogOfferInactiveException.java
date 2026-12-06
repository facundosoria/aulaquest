package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Thrown when a resolved {@code CourseCatalogOfferEntity} belongs to the
 * requested course but is not {@code active} (unpublished), so it is
 * visible in the catalog but not currently purchasable.
 */
public class CatalogOfferInactiveException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception with a descriptive error message.
     *
     * @param message explanatory error message
     */
    public CatalogOfferInactiveException(String message) {
        this(message, Map.of());
    }

    /**
     * Constructs the exception with a descriptive error message and the
     * message params (offerId).
     *
     * @param message explanatory error message
     * @param messageParams variable data of the message
     */
    public CatalogOfferInactiveException(String message, Map<String, Object> messageParams) {
        this(message, messageParams, null);
    }

    /**
     * Constructs the exception with a descriptive error message, message
     * params and the underlying cause.
     *
     * @param message explanatory error message
     * @param messageParams variable data of the message
     * @param cause underlying cause
     */
    public CatalogOfferInactiveException(String message, Map<String, Object> messageParams, Throwable cause) {
        super(HttpStatus.CONFLICT, MarketErrorCode.MARKET_OFFER_INACTIVE, messageParams, message, cause);
    }
}
