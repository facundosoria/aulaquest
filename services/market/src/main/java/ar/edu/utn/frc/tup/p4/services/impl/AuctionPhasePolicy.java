package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionPhase;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * Server-clock auction phase policy (US-8396 T01): resolves whether other
 * students' bids are visible at a given instant. It is pure and read-only: it
 * never reads a clock and never modifies the auction, so callers supply the
 * instant and own the single read of the clock.
 */
public final class AuctionPhasePolicy {

    private AuctionPhasePolicy() {
        // static policy, not instantiable
    }

    /**
     * Resolves the phase of an auction at the supplied instant. The boundary
     * is inclusive and there is no clamp at {@code endsAt}. Any auction whose
     * final phase cannot be computed resolves to {@link AuctionPhase#BLIND},
     * so other bids stay hidden.
     *
     * @param auction persisted aggregate, never {@code null}
     * @param now     instant to judge, never {@code null}
     * @return the phase of the auction at {@code now}
     */
    public static AuctionPhase phaseAt(AuctionEntity auction, LocalDateTime now) {
        Optional<LocalDateTime> start = finalPhaseStart(auction);
        if (start.isEmpty()) {
            return AuctionPhase.BLIND;
        }
        return now.isBefore(start.get()) ? AuctionPhase.VISIBLE : AuctionPhase.FINAL_BLIND;
    }

    /**
     * Computes when the final blind phase starts: {@code endsAt} minus the
     * configured final phase minutes, applied as stored.
     *
     * @param auction persisted aggregate, never {@code null}
     * @return the start instant for a visible-mode auction with both values,
     *         empty otherwise
     */
    public static Optional<LocalDateTime> finalPhaseStart(AuctionEntity auction) {
        if (auction.getMode() != AuctionMode.VISIBLE
                || auction.getEndsAt() == null || auction.getFinalPhaseMinutes() == null) {
            return Optional.empty();
        }
        return Optional.of(auction.getEndsAt().minusMinutes(auction.getFinalPhaseMinutes()));
    }
}
