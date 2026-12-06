package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionCancelCause;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.services.AiCreditOrderService;
import ar.edu.utn.frc.tup.p4.services.AuctionBidReleaser;
import ar.edu.utn.frc.tup.p4.services.AuctionNoticePublisher;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Cancels a settling auction of an archived cohort whose winner charge did not
 * win (GitHub #357, Task #14266). The cohort archive and the answer to a
 * failed charge of a {@code cancel_pending} auction both end here, so the two
 * paths cancel exactly the same way. It runs inside the caller's transaction:
 * every release and the notice go through the outbox.
 */
@Component
@RequiredArgsConstructor
public class SettlingAuctionCanceller {

    /** Logger of the cancellations. */
    private static final Logger LOG = LoggerFactory.getLogger(SettlingAuctionCanceller.class);

    /** Auction persistence. */
    private final AuctionRepository auctions;
    /** Bid persistence, for the winner's hold. */
    private final AuctionBidRepository bids;
    /** Settlement steps, to know whether the winner was charged. */
    private final AuctionSettlementStepRepository steps;
    /** One release per bid that still holds coins. */
    private final AuctionBidReleaser releaser;
    /** Tells the bidders the auction was cancelled. */
    private final AuctionNoticePublisher notices;
    /** Releases the credits reserved for an AI credits auction. */
    private final AiCreditOrderService aiCredits;

    /**
     * Tells whether Accounting confirmed the winner's charge, so the auction
     * must settle instead of being cancelled.
     *
     * @param auction settling auction
     * @return {@code true} when its {@code LEDGER_CONFIRM} step is confirmed
     */
    public boolean chargeConfirmed(AuctionEntity auction) {
        return auction.getWinnerBidId() != null && steps.findByOrganizationIdAndStepTypeAndBidId(
                        auction.getOrganizationId(), AuctionSettlementStepType.LEDGER_CONFIRM, auction.getWinnerBidId())
                .map(step -> step.getStatus() == AuctionSettlementStepStatus.CONFIRMED)
                .orElse(false);
    }

    /**
     * Cancels the auction: moves it to {@code CANCELLED}, requests one
     * {@code AUCTION_CANCELLED} release per bid still holding coins (the
     * winner's included), schedules the release of an AI credits reservation,
     * and announces it with {@code COURSE_ARCHIVED}.
     *
     * @param auction settling auction, locked by the caller
     * @return the saved, cancelled auction
     */
    public AuctionEntity cancel(AuctionEntity auction) {
        AuctionStatus before = auction.getStatus();
        auction.transitionTo(AuctionStatus.CANCELLED);
        AuctionEntity cancelled = auctions.saveAndFlush(auction);
        int released = releaser.releaseBidHolds(cancelled, BankHoldReleaseReason.AUCTION_CANCELLED);
        if (cancelled.getItemSnapshot() != null && cancelled.getItemSnapshot().getItemType() == ItemType.AI_CREDITS) {
            aiCredits.scheduleCancellation(cancelled.getId(), winnerHoldId(cancelled));
        }
        notices.cancelled(cancelled, AuctionCancelCause.COURSE_ARCHIVED);
        LOG.info("Cancelled {} auction of an archived cohort: auctionId={}, organizationId={}, released={}",
                before, cancelled.getId(), cancelled.getOrganizationId(), released);
        return cancelled;
    }

    /**
     * Reads the winner's hold, which LLM uses to check the winner was not charged.
     *
     * @param auction cancelled auction
     * @return the winner's hold, or {@code null} when there is none
     */
    private String winnerHoldId(AuctionEntity auction) {
        if (auction.getWinnerBidId() == null) {
            return null;
        }
        return bids.findById(auction.getWinnerBidId()).map(AuctionBidEntity::getHoldId).orElse(null);
    }
}
