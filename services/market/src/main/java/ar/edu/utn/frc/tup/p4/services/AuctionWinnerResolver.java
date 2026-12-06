package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.AuctionWinnerResolutionEntity;
import ar.edu.utn.frc.tup.p4.models.AuctionBidCandidate;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

/**
 * Resolves the winning bid of an auction exactly once (US #8397, Task
 * #12132).
 *
 * <p>The bid holding the top amount wins. When several bids are tied at the
 * top, the tie-break rule in force ({@link AuctionTieBreakRule}, DEC-014)
 * draws among them in ascending bid id order. The result and its evidence are
 * stored before they are returned; any later evaluation, retried or
 * concurrent, returns the stored result and never draws again. The resolver
 * does not decide which bids are confirmed nor touch the auction status:
 * the closure flow does both.</p>
 */
public interface AuctionWinnerResolver {

    /**
     * Returns the stored resolution of the auction or resolves it now.
     * @param organizationId organization of the auction
     * @param auctionId auction to resolve
     * @param confirmedBids confirmed bids of the auction, with distinct ids;
     *                      ignored when the auction is already resolved
     * @return the single resolution of the auction
     */
    AuctionWinnerResolutionEntity resolve(UUID organizationId, UUID auctionId,
            Collection<AuctionBidCandidate> confirmedBids);

    /**
     * Reads the stored resolution without resolving.
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @return the resolution, or empty when the auction is not resolved yet
     */
    Optional<AuctionWinnerResolutionEntity> find(UUID organizationId, UUID auctionId);
}
