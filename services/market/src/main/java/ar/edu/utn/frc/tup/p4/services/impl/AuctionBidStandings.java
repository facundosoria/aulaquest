package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Recomputes the visible {@code ACTIVE}/{@code OUTBID} standings of an
 * auction from its confirmed bids (#8412). Shared by the hold answers, when a
 * bid is confirmed, and by the unenrollment, when a bid stops counting
 * (US-8398 T03).
 */
@Component
@RequiredArgsConstructor
public class AuctionBidStandings {

    /** Bid repository. */
    private final AuctionBidRepository bids;

    /**
     * Recomputes the standings: only a visible auction outside its sealed
     * final phase reveals comparisons, so a blind auction, the sealed phase
     * and an auction past {@code ends_at} leave every status untouched.
     * The bids it moves from {@code ACTIVE} to {@code OUTBID} are returned, so
     * the caller can announce that a confirmed bid took the lead (US-8395 /
     * Task-11471); outside the visible phase the list is always empty, the
     * same single phase policy that hides the comparison.
     *
     * @param auction auction whose standings are refreshed
     * @param now application instant
     * @return confirmed bids that stopped leading, in identifier order
     */
    public List<AuctionBidEntity> refresh(AuctionEntity auction, LocalDateTime now) {
        if (auction.getMode() != AuctionMode.VISIBLE || isPastEnd(auction, now)
                || AuctionQueryService.isVisibleFinalPhase(auction, now)) {
            return List.of();
        }
        List<AuctionBidEntity> confirmed = bids.findByOrganizationIdAndAuctionIdAndStatusInOrderByIdAsc(
                auction.getOrganizationId(), auction.getId(), AuctionBidStatus.confirmed());
        Optional<BigDecimal> best = confirmed.stream().map(AuctionBidEntity::getAmount)
                .filter(Objects::nonNull).max(Comparator.naturalOrder());
        if (best.isEmpty()) {
            return List.of();
        }
        List<AuctionBidEntity> displaced = new ArrayList<>();
        confirmed.stream()
                .filter(candidate -> candidate.getStatus() == AuctionBidStatus.ACTIVE
                        || candidate.getStatus() == AuctionBidStatus.OUTBID)
                .forEach(candidate -> {
                    AuctionBidStatus next = candidate.getAmount().compareTo(best.get()) == 0
                            ? AuctionBidStatus.ACTIVE : AuctionBidStatus.OUTBID;
                    if (candidate.getStatus() == AuctionBidStatus.ACTIVE && next == AuctionBidStatus.OUTBID) {
                        displaced.add(candidate);
                    }
                    candidate.setStatus(next);
                });
        return displaced;
    }

    /**
     * Tells whether the auction stopped taking bids: it is no longer open
     * (an early manual close keeps a future {@code ends_at}) or it reached
     * its closing time.
     *
     * @param auction auction to judge
     * @param now application instant
     * @return true when the auction is not open or its end is not ahead
     */
    private static boolean isPastEnd(AuctionEntity auction, LocalDateTime now) {
        return auction.getStatus() != AuctionStatus.OPEN
                || auction.getEndsAt() != null && !now.isBefore(auction.getEndsAt());
    }
}
