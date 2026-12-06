package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.UUID;

/**
 * Thrown when the authenticated student has no confirmed bid in the auction
 * (404 {@code MARKET_AUCTION_OWN_BID_NOT_FOUND}, US-8396, Task-11470).
 */
public class AuctionOwnBidNotFoundException extends MarketException {

    /** Serial version UID for serialization. */
    private static final long serialVersionUID = 1L;

    /**
     * Builds the coded rejection without exposing other students' data.
     *
     * @param auctionId auction the student has no confirmed bid in
     */
    public AuctionOwnBidNotFoundException(UUID auctionId) {
        super(HttpStatus.NOT_FOUND, MarketErrorCode.MARKET_AUCTION_OWN_BID_NOT_FOUND,
                params("auctionId", auctionId), "No tenés una oferta confirmada en esta subasta.");
    }
}
