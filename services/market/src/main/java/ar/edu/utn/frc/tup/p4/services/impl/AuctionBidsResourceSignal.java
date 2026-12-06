package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.ResourceChangedPublisher;
import ar.edu.utn.frc.tup.p4.dtos.events.ResourceChangedPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Signals {@code market.auction-bids} to the course staff (tpi-market#445)
 * when a bid changes what the staff bids table shows: a confirmed bid or
 * increase, a withdrawal, a new winner, or the winner of a cancelled auction
 * released. Called inside the transaction of the change, after it; one row
 * per auction and transaction.
 */
@Component
@RequiredArgsConstructor
public class AuctionBidsResourceSignal {

    /** Resource of the staff bids table in the push channel. */
    public static final String RESOURCE = "market.auction-bids";

    /** Scope key of the auction. */
    public static final String SCOPE_AUCTION_ID = "auction_id";

    /** {@code RESOURCE_CHANGED} outbox port. */
    private final ResourceChangedPublisher resourceChangedPublisher;

    /**
     * Signals the auction of the bid; the bid is the outbox aggregate.
     *
     * @param bid the bid just changed
     */
    public void changed(AuctionBidEntity bid) {
        resourceChangedPublisher.publish(bid.getOrganizationId(), bid.getCourseId(), bid.getId(),
                ResourceChangedPayloadDto.forCourseStaff(RESOURCE, bid.getCourseId(), SCOPE_AUCTION_ID,
                        bid.getAuctionId()));
    }

    /**
     * Signals a release only when it took the winner of a cancelled auction
     * back to active. The other released states already show as active or
     * withdrawn, so the table does not change.
     *
     * @param bid the bid just released
     * @param previous state of the bid before the release
     */
    public void released(AuctionBidEntity bid, AuctionBidStatus previous) {
        if (previous == AuctionBidStatus.WINNING) {
            changed(bid);
        }
    }
}
