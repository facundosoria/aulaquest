package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionCancelCause;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionArchiveService;
import ar.edu.utn.frc.tup.p4.services.AuctionBidReleaser;
import ar.edu.utn.frc.tup.p4.services.AuctionNoticePublisher;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Cancels the draft, scheduled and open auctions of an archived cohort
 * (US-8398 T02 / Task-8421, issue #357), and ends its settling auctions by
 * what happened first (Task #14266): an auction whose winner charge did not
 * win is cancelled, and one whose charge is in flight is marked
 * {@code cancel_pending}. It is the internal path of CA6: no professor or
 * market availability gate applies, because the archived cohort is exactly
 * the disabled market.
 */
@Service
@RequiredArgsConstructor
public class AuctionArchiveServiceImpl implements AuctionArchiveService {

    /** Logger of the archive reaction. */
    private static final Logger LOG = LoggerFactory.getLogger(AuctionArchiveServiceImpl.class);

    /** States the archive cancels outright, as before any settlement. */
    private static final Set<AuctionStatus> CANCELLABLE =
            EnumSet.of(AuctionStatus.DRAFT, AuctionStatus.SCHEDULED, AuctionStatus.OPEN);

    /**
     * Every state the archive locks: the cancellable ones and the settling
     * ones whose charge may not have won. From {@code CREDITING_ITEM} on, the
     * charge won and the auction settles as usual.
     */
    private static final Set<AuctionStatus> LOCKED = EnumSet.of(AuctionStatus.DRAFT, AuctionStatus.SCHEDULED,
            AuctionStatus.OPEN, AuctionStatus.EVALUATING_WINNER, AuctionStatus.CONFIRMING_LEDGER,
            AuctionStatus.FAILED_SETTLEMENT);

    /** Auction aggregate persistence. */
    private final AuctionRepository auctions;
    /** One release per bidder of each cancelled auction. */
    private final AuctionBidReleaser releaser;
    /** Announces each cancelled auction (US-8395 / Task-11471). */
    private final AuctionNoticePublisher notices;
    /** Cancels a settling auction whose charge did not win (Task #14266). */
    private final SettlingAuctionCanceller settlingCanceller;

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public int cancelAuctionsOnCohortArchived(UUID organizationId, String courseId) {
        if (courseId == null || courseId.isBlank()) {
            return 0;
        }
        // Auctions are found by (organization, course), like the goals of the same event.
        List<AuctionEntity> found = auctions.findByOrganizationIdAndCourseIdAndStatusInForUpdate(organizationId,
                courseId, LOCKED);
        int cancelledCount = 0;
        for (AuctionEntity auction : found) {
            if (!CANCELLABLE.contains(auction.getStatus())) {
                cancelledCount += endSettling(auction, organizationId, courseId) ? 1 : 0;
                continue;
            }
            AuctionStatus before = auction.getStatus();
            auction.transitionTo(AuctionStatus.CANCELLED);
            AuctionEntity cancelled = auctions.saveAndFlush(auction);
            // Only an open auction has bids, hence holds.
            // The notice skips auctions that never opened.
            int released = before == AuctionStatus.OPEN
                    ? releaser.releaseBidHolds(cancelled, BankHoldReleaseReason.AUCTION_CANCELLED)
                    : 0;
            notices.cancelled(cancelled, AuctionCancelCause.COURSE_ARCHIVED);
            LOG.info("Cancelled {} auction for archived cohort: auctionId={}, organizationId={}, courseId={}, "
                    + "released={}", before, auction.getId(), organizationId, courseId, released);
            cancelledCount++;
        }
        return cancelledCount;
    }

    /**
     * Ends one settling auction by what happened first: a charge in flight
     * marks it {@code cancel_pending}, a charge not requested or not won
     * cancels it, and a charge that won leaves it to settle.
     *
     * @param auction settling auction, locked
     * @param organizationId organization of the event
     * @param courseId archived cohort
     * @return {@code true} when the auction was cancelled
     */
    private boolean endSettling(AuctionEntity auction, UUID organizationId, String courseId) {
        if (auction.getStatus() == AuctionStatus.CONFIRMING_LEDGER) {
            auction.markCancelPending();
            auctions.saveAndFlush(auction);
            LOG.info("Auction charge in flight for archived cohort, marked cancel_pending: auctionId={}, "
                    + "organizationId={}, courseId={}", auction.getId(), organizationId, courseId);
            return false;
        }
        if (auction.getStatus() == AuctionStatus.FAILED_SETTLEMENT && settlingCanceller.chargeConfirmed(auction)) {
            LOG.info("Auction charge already confirmed for archived cohort, left to settle: auctionId={}, "
                    + "organizationId={}, courseId={}", auction.getId(), organizationId, courseId);
            return false;
        }
        settlingCanceller.cancel(auction);
        return true;
    }
}
