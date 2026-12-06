package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionWinnerResolutionEntity;
import ar.edu.utn.frc.tup.p4.models.AuctionBidCandidate;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionSettlementLedger;
import ar.edu.utn.frc.tup.p4.services.AuctionWinnerResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Short database transaction evaluating the winner of one auction
 * (Task-8418). The auction is reloaded and checked again before any change,
 * so one that a concurrent run or a cancellation already changed is left
 * untouched.
 *
 * <p>Inside the single transaction it resolves the winner before anything
 * else ({@link AuctionWinnerResolver} must run outside the ledger lock),
 * stores {@code winner_bid_id} and {@code final_amount} on the auction and
 * flushes it, so a lost optimistic lock rolls everything back, and finally
 * registers the settlement with every other confirmed bid as a loser. The
 * auction stays in {@code EVALUATING_WINNER}: the state transition, the bid
 * statuses and any outbox message belong to the settlement execution, which
 * is not ratified yet.</p>
 */
@Component
@RequiredArgsConstructor
public class AuctionWinnerEvaluationWriter {

    /** Auction aggregate persistence. */
    private final AuctionRepository auctions;
    /** Bid persistence, for the confirmed candidates. */
    private final AuctionBidRepository bids;
    /** Winner resolution, stored once per auction. */
    private final AuctionWinnerResolver resolver;
    /** Settlement step registration. */
    private final AuctionSettlementLedger ledger;

    /** Result of one evaluation attempt. */
    public enum Outcome {
        /** The winner was resolved without a draw and the settlement registered. */
        EVALUATED,
        /** The winner was drawn among tied bids and the settlement registered. */
        TIE_DRAWN,
        /** Auction no longer awaiting evaluation as read by the sweep. */
        SKIPPED,
        /** No confirmed bid is left to evaluate; nothing was changed. */
        NO_CONFIRMED_BIDS
    }

    /**
     * Evaluates the winner when the auction is still the one the sweep read.
     * A concurrent run or cancellation that already changed the row makes the
     * flush fail with an optimistic locking exception, which rolls this one
     * back. An auction without any confirmed bid left is reported as
     * {@link Outcome#NO_CONFIRMED_BIDS} and left untouched.
     * @param organizationId organization read by the sweep
     * @param auctionId auction identifier
     * @param expectedVersion version the sweep read
     * @return what happened to the auction
     */
    @Transactional
    public Outcome evaluate(UUID organizationId, UUID auctionId, long expectedVersion) {
        AuctionEntity auction = auctions.findByOrganizationIdAndId(organizationId, auctionId).orElse(null);
        if (auction == null || auction.getStatus() != AuctionStatus.EVALUATING_WINNER
                || !Objects.equals(auction.getVersion(), expectedVersion)
                || resolver.find(organizationId, auctionId)
                        .filter(AuctionWinnerResolutionEntity::isSettlementRegistered)
                        .isPresent()) {
            return Outcome.SKIPPED;
        }
        List<AuctionBidEntity> confirmed =
                bids.findByOrganizationIdAndAuctionIdAndStatusInOrderByIdAsc(organizationId, auctionId,
                AuctionBidStatus.confirmed());
        if (confirmed.isEmpty()) {
            return Outcome.NO_CONFIRMED_BIDS;
        }
        AuctionWinnerResolutionEntity resolution = resolver.resolve(organizationId, auctionId, confirmed.stream()
                .map(bid -> new AuctionBidCandidate(bid.getId(), bid.getAmount())).toList());
        auction.recordWinner(resolution.getWinningBidId(), resolution.getTopAmount());
        auctions.saveAndFlush(auction);
        ledger.registerSettlement(organizationId, auctionId, confirmed.stream().map(AuctionBidEntity::getId)
                .filter(id -> !id.equals(resolution.getWinningBidId())).toList());
        return resolution.getDrawnValue() == null ? Outcome.EVALUATED : Outcome.TIE_DRAWN;
    }
}
