package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;

/**
 * Releases the coin holds that back the bids of one auction: one
 * {@code HOLD_RELEASE_REQUESTED} per bidder, never one per {@code orderId}
 * (DEC-014). Runs inside the caller's transaction, so the outbox rows commit
 * together with the auction state that caused them (US-8398).
 */
public interface AuctionBidReleaser {

    /**
     * Requests the release of every active bid hold of the auction.
     *
     * @param auction locked auction whose bid holds are released
     * @param reason  release reason sent to Accounting
     * @return number of release commands written
     */
    int releaseBidHolds(AuctionEntity auction, BankHoldReleaseReason reason);
}
