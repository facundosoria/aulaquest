package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

/**
 * Historical deleted offers remain visible for management but cannot be edited.
 */
public class LegacyOfferReadOnlyException extends OfferUpdateNotAllowedException {

    /** Serialization identifier. */
    private static final long serialVersionUID = 1L;

    /** Builds an actionable conflict without silently restoring historical data. */
    public LegacyOfferReadOnlyException() {
        this(null);
    }

    /**
     * Builds the conflict for the given offer (US-9515).
     *
     * @param offerId identifier of the legacy offer, may be null
     */
    public LegacyOfferReadOnlyException(Long offerId) {
        super(HttpStatus.CONFLICT, MarketErrorCode.MARKET_OFFER_LEGACY_READ_ONLY, params("offerId", offerId),
                "active", "Legacy deleted offers are read-only; publish a new offer instead.");
    }
}
