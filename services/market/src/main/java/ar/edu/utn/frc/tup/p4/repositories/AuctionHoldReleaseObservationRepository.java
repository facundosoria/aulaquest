package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AuctionHoldReleaseObservationEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence of the holds seen released for auction bids (US #8397, Task
 * #8419), keyed by hold id.
 */
@Repository
public interface AuctionHoldReleaseObservationRepository
        extends JpaRepository<AuctionHoldReleaseObservationEntity, String> {

    /**
     * Finds the observation of a hold inside its organization.
     * @param organizationId organization of the bid that held it
     * @param holdId observed hold
     * @return the observation, or empty when none was kept in the organization
     */
    Optional<AuctionHoldReleaseObservationEntity> findByOrganizationIdAndHoldId(UUID organizationId, String holdId);

    /**
     * Stores the observation of a hold unless one exists. The conflict is
     * resolved by the database, so a concurrent observation of the same hold
     * neither overwrites the first nor fails.
     * @param organizationId organization of the bid
     * @param holdId released hold
     * @param bidId bid that held it
     * @param eventId event id of the answer
     * @param reason release reason, or {@code null}
     * @param observedAt observation moment
     * @return 1 when stored, 0 when the hold was already observed
     */
    @Modifying
    @Query(value = """
            insert into auction_hold_release_observations
                (organization_id, hold_id, bid_id, event_id, reason, observed_at)
            values (:organizationId, :holdId, :bidId, :eventId, :reason, :observedAt)
            on conflict do nothing
            """, nativeQuery = true)
    int insertIfAbsent(@Param("organizationId") UUID organizationId, @Param("holdId") String holdId,
            @Param("bidId") Long bidId,
            @Param("eventId") UUID eventId, @Param("reason") String reason,
            @Param("observedAt") LocalDateTime observedAt);
}
