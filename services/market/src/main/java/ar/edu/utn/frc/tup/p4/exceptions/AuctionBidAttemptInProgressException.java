package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.UUID;

/** Raised when a new key races or follows an existing pending bid attempt. */
public class AuctionBidAttemptInProgressException extends MarketException {

    private static final long serialVersionUID = 1L;

    /**
     * Builds the coded conflict.
     * @param auctionId auction with the pending request
     */
    public AuctionBidAttemptInProgressException(UUID auctionId) {
        super(HttpStatus.CONFLICT, MarketErrorCode.MARKET_AUCTION_BID_ATTEMPT_IN_PROGRESS,
                params("auctionId", auctionId),
                "Ya tenés una oferta pendiente en esta subasta. Esperá a que termine.");
    }
}
