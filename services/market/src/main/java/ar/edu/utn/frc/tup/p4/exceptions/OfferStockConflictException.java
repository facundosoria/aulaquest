package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Conflicting stock-mode transition while existing purchases are unsettled.
 */
public class OfferStockConflictException extends OfferUpdateNotAllowedException {

    /** Serialization identifier. */
    private static final long serialVersionUID = 1L;

    /**
     * Builds an actionable total-stock conflict that requires reconciling
     * the stock counters.
     *
     * @param message explanation for the caller
     */
    public OfferStockConflictException(String message) {
        this(message, MarketErrorCode.MARKET_STOCK_RECONCILE_REQUIRED, Map.of());
    }

    /**
     * Builds a coded total-stock conflict (US-9515).
     *
     * @param message explanation for the caller
     * @param code {@code MARKET_STOCK_RECONCILE_REQUIRED} or
     *     {@code MARKET_STOCK_PURCHASES_IN_FLIGHT}
     * @param messageParams variable data of the message ({@code offerId})
     */
    public OfferStockConflictException(String message, MarketErrorCode code, Map<String, Object> messageParams) {
        super(HttpStatus.CONFLICT, code, messageParams, "totalStock", message);
    }
}
