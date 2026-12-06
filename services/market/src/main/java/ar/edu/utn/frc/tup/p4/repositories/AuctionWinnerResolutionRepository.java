package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AuctionWinnerResolutionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence access to auction winner resolutions, keyed by auction
 * (US #8397, Task #12132).
 *
 * <p>The inserts are idempotent PostgreSQL statements
 * ({@code ON CONFLICT DO NOTHING}): a concurrent resolution of the same
 * auction does not abort the caller's transaction, it just inserts nothing.
 * The conflict has no target on purpose: two concurrent inserts of the same
 * auction can collide on the composite unique key {@code (auction_id,
 * winning_bid_id)} before the primary key, and both must be ignored.
 * They need PostgreSQL; the H2 test schema does not run them.</p>
 */
public interface AuctionWinnerResolutionRepository extends JpaRepository<AuctionWinnerResolutionEntity, UUID> {

    /**
     * Finds a resolution within its auction organization.
     * @param organizationId organization of the auction
     * @param auctionId resolved auction
     * @return matching resolution, or empty
     */
    Optional<AuctionWinnerResolutionEntity> findByOrganizationIdAndAuctionId(UUID organizationId, UUID auctionId);

    /**
     * Inserts the resolution with its candidates unless the auction already
     * has one; the candidates are written only when the resolution was.
     * @param resolution new resolution
     * @return {@code true} when this call stored the resolution
     */
    default boolean insertIfAbsent(AuctionWinnerResolutionEntity resolution) {
        int inserted = insertResolutionIfAbsent(resolution);
        if (inserted == 0) {
            return false;
        }
        List<Long> candidates = resolution.getCandidateBidIds();
        for (int position = 0; position < candidates.size(); position++) {
            insertCandidate(resolution.getOrganizationId(), resolution.getAuctionId(),
                    candidates.get(position), position);
        }
        return true;
    }

    /**
     * Inserts the resolution row unless the auction already has one.
     * @param resolution immutable evidence including its organization
     * @return 1 when inserted, 0 when the auction was already resolved
     */
    @Modifying
    @Query(value = """
            insert into auction_winner_resolutions (organization_id, auction_id, winning_bid_id,
                top_amount, candidate_count, rule, drawn_value, resolved_at)
            values (:#{#resolution.organizationId}, :#{#resolution.auctionId}, :#{#resolution.winningBidId},
                :#{#resolution.topAmount}, :#{#resolution.candidateCount}, :#{#resolution.rule},
                cast(:#{#resolution.drawnValue} as integer), :#{#resolution.resolvedAt})
            on conflict do nothing
            """, nativeQuery = true)
    int insertResolutionIfAbsent(@Param("resolution") AuctionWinnerResolutionEntity resolution);

    /**
     * Inserts one candidate of a stored resolution.
     * @param organizationId organization of the auction
     * @param auctionId resolved auction
     * @param bidId candidate bid
     * @param position its zero-based position, the face of the die
     * @return number of rows inserted
     */
    @Modifying
    @Query(value = """
            insert into auction_winner_candidates (organization_id, auction_id, bid_id, position)
            values (:organizationId, :auctionId, :bidId, :position)
            """, nativeQuery = true)
    int insertCandidate(@Param("organizationId") UUID organizationId, @Param("auctionId") UUID auctionId,
            @Param("bidId") Long bidId,
            @Param("position") int position);
}
