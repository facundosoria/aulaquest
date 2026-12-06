package ar.edu.utn.frc.tup.p4.repositories;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Highest confirmed bid amount of one auction, read in a single grouped query by
 * {@link AuctionBidRepository#findBestAmounts}.
 */
public interface AuctionBestBidView {

    /**
     * Auction the amount belongs to.
     *
     * @return auction identifier
     */
    UUID getAuctionId();

    /**
     * Highest amount among the counted bids of the auction.
     *
     * @return the best confirmed amount
     */
    BigDecimal getAmount();
}
