package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidRevisionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRevisionRepository;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionPhasePolicy;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Shared bid fixture of the best-bid acceptance tests (US-8396 T01 / Task-8415):
 * the same five bids in every auction, so the live best is always 15.
 */
final class AuctionBidSeeds {

    private AuctionBidSeeds() {
    }

    /**
     * Seeds the bids of one auction, each from a distinct student (a student
     * holds one bid per auction): the counted ACTIVE 15 and OUTBID 12, and the
     * uncounted HOLD_REQUESTED 99, REJECTED 98 and RELEASED 97.
     *
     * @param bids    repository the bids are saved through
     * @param auction persisted auction the bids belong to
     * @return the five bids, in the order above
     */
    static List<AuctionBidEntity> seed(AuctionBidRepository bids, AuctionEntity auction) {
        return List.of(
                place(bids, auction, "bidder-1", "15", AuctionBidStatus.ACTIVE),
                place(bids, auction, "bidder-2", "12", AuctionBidStatus.OUTBID),
                place(bids, auction, "bidder-3", "99", AuctionBidStatus.HOLD_REQUESTED),
                place(bids, auction, "bidder-4", "98", AuctionBidStatus.REJECTED),
                place(bids, auction, "bidder-5", "97", AuctionBidStatus.RELEASED));
    }

    /**
     * Seeds the five bids of {@link #seed} and the confirmed revisions that fix the frozen best of a
     * visible auction around its final phase start: bidder-1 confirmed 15 two minutes before it,
     * bidder-5 (a RELEASED bid) confirmed 40 one microsecond before it and bidder-2 confirmed 60 exactly
     * at it. The frozen best is 40 (strict cutoff, released bids still count) while the live best stays 15.
     * The revision totals are deliberately independent of the stored bid amounts: the frozen query never
     * joins the bids.
     *
     * @param bids      repository the bids are saved through
     * @param attempts  repository the confirmed attempts are saved through
     * @param revisions repository the revisions are saved through
     * @param auction   persisted visible auction with an end and final phase minutes
     */
    static void seedFrozen(AuctionBidRepository bids, AuctionBidAttemptRepository attempts,
                           AuctionBidRevisionRepository revisions, AuctionEntity auction) {
        LocalDateTime cutoff = AuctionPhasePolicy.finalPhaseStart(auction).orElseThrow();
        Map<String, AuctionBidEntity> byStudent = seed(bids, auction).stream()
                .collect(Collectors.toMap(AuctionBidEntity::getStudentId, Function.identity()));
        confirm(attempts, revisions, byStudent.get("bidder-1"), "15", cutoff.minusMinutes(2));
        confirm(attempts, revisions, byStudent.get("bidder-5"), "40", cutoff.minusNanos(1_000));
        confirm(attempts, revisions, byStudent.get("bidder-2"), "60", cutoff);
    }

    private static AuctionBidEntity place(AuctionBidRepository bids, AuctionEntity auction, String student,
                                          String amount, AuctionBidStatus status) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction, student, new BigDecimal(amount));
        bid.setStatus(status);
        return bids.saveAndFlush(bid);
    }

    private static void confirm(AuctionBidAttemptRepository attempts, AuctionBidRevisionRepository revisions,
                                AuctionBidEntity bid, String total, LocalDateTime confirmedAt) {
        AuctionBidAttemptEntity attempt = attempts.saveAndFlush(AuctionBidAttemptEntity.pending(
                bid.getOrganizationId(), bid.getAuctionId(), bid.getStudentId(), new BigDecimal(total),
                "seed-" + bid.getStudentId(), "d".repeat(64)));
        attempt.confirmWith(bid.getId());
        attempts.saveAndFlush(attempt);
        revisions.saveAndFlush(AuctionBidRevisionEntity.confirmed(bid.getOrganizationId(), bid.getId(),
                bid.getAuctionId(), attempt.getId(), 1L, new BigDecimal(total), confirmedAt));
    }
}
