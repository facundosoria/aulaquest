package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRevisionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Best bid of an auction frozen at the start of its final blind phase
 * (US-8396 T01 / Task-8415): the highest confirmed total among the revisions
 * confirmed strictly before {@code ends_at - final_phase_minutes}.
 *
 * <p>It is the single source of truth for the best bid that students see in
 * the final blind phase and for the T#8416-1 admission minimum (frozen best
 * plus {@code min_increment}) of #8411. Admission must call this component
 * instead of re-deriving the cutoff or querying the revisions itself, so the
 * displayed value and the admitted one cannot diverge.</p>
 *
 * <p>The cutoff is strict and the value is read from the confirmed history,
 * so it never changes once the cutoff has passed, except for the window the
 * confirmation transaction leaves open: a revision stamped just before the
 * cutoff can commit just after it, and the window is bounded by that
 * transaction.</p>
 */
@Component
@RequiredArgsConstructor
public class AuctionFrozenBestBid {

    /**
     * Confirmed revision history, the only source of the frozen best.
     */
    private final AuctionBidRevisionRepository revisions;

    /**
     * Computes the frozen best bid of one auction. It does not judge the
     * phase: the value is final only once the cutoff has passed, so callers
     * use it only for an auction in the final blind phase. An auction without
     * a cutoff (blind mode, or visible without its end or final phase
     * minutes) answers empty without reading any revision.
     *
     * @param auction persisted auction, never {@code null}
     * @return the greatest confirmed total before the cutoff, empty when there
     *         is no cutoff or no revision precedes it
     */
    public Optional<BigDecimal> of(AuctionEntity auction) {
        return AuctionPhasePolicy.finalPhaseStart(auction)
                .flatMap(cutoff -> revisions.findMaxConfirmedTotalAmountByAuctionIdAndConfirmedAtBefore(
                        auction.getId(), cutoff));
    }
}
