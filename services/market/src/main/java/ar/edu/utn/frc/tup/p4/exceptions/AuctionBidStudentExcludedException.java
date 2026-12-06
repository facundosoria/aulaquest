package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.UUID;

/** Raised when a persisted exclusion prevents a student from bidding. */
public class AuctionBidStudentExcludedException extends MarketException {

    private static final long serialVersionUID = 1L;

    /**
     * Builds the coded rejection without exposing another student's data.
     * @param auctionId auction that excludes the requester
     */
    public AuctionBidStudentExcludedException(UUID auctionId) {
        super(HttpStatus.FORBIDDEN, MarketErrorCode.MARKET_AUCTION_BID_STUDENT_EXCLUDED,
                params("auctionId", auctionId), "No podés ofertar en esta subasta.");
    }
}
