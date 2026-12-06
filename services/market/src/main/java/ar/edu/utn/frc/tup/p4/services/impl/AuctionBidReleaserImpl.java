package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionBidReleaser;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Writes one {@code HOLD_RELEASE_REQUESTED} per bid that holds coins, routed as
 * its own {@code AUCTION_BID} aggregate (DEC-038). A bid still waiting for its
 * hold ({@code HOLD_REQUESTED}) has nothing to release yet: its late
 * {@code HOLD_CREATED} is resolved by the bid port (US-8398 CA5, US-8395).
 * The bid keeps its state until Accounting answers {@code HOLD_RELEASED}.
 */
@Component
@RequiredArgsConstructor
public class AuctionBidReleaserImpl implements AuctionBidReleaser {

    /** Bid states whose hold Accounting granted and still keeps. */
    private static final Set<AuctionBidStatus> HOLDING = EnumSet.of(AuctionBidStatus.ACTIVE,
            AuctionBidStatus.OUTBID, AuctionBidStatus.WINNING);

    /** Logger of the release requests. */
    private static final Logger LOG = LoggerFactory.getLogger(AuctionBidReleaserImpl.class);

    /** Bids of the auction. */
    private final AuctionBidRepository bids;
    /** Outbox-backed Accounting hold commands. */
    private final BankHoldClient holdClient;

    /**
     * {@inheritDoc}
     */
    @Override
    public int releaseBidHolds(AuctionEntity auction, BankHoldReleaseReason reason) {
        Objects.requireNonNull(auction, "auction must not be null");
        Objects.requireNonNull(reason, "reason must not be null");
        List<AuctionBidEntity> holding = bids.findByOrganizationIdAndAuctionIdAndStatusInOrderByIdAsc(
                auction.getOrganizationId(), auction.getId(), HOLDING);
        int released = 0;
        for (AuctionBidEntity bid : holding) {
            if (release(auction, bid, reason)) {
                released++;
            }
        }
        LOG.info("auction_bid_release auctionId={} reason={} released={}", auction.getId(), reason, released);
        return released;
    }

    /**
     * Writes the release command of one bid, routed as its own aggregate.
     *
     * @param auction auction the bid belongs to; its organization routes the command
     * @param bid    bid whose hold is released
     * @param reason release reason sent to Accounting
     * @return true when the bid held a granted hold and its release was written
     */
    private boolean release(AuctionEntity auction, AuctionBidEntity bid, BankHoldReleaseReason reason) {
        if (bid.getHoldId() == null || bid.getHoldId().isBlank()) {
            return false;
        }
        holdClient.releaseHold(SagaRouting.auctionBid(bid.getId(), bid.getStudentId(), bid.getCourseId(),
                auction.getOrganizationId()),
                new BankHoldReleaseRequestDto(null, bid.getHoldId(), reason));
        return true;
    }
}
