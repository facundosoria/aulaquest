package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidExclusionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/** Persistence access to student exclusions from auction bidding. */
public interface AuctionBidExclusionRepository extends JpaRepository<AuctionBidExclusionEntity, Long> {

    /**
     * Finds a student's exclusion from an auction of an organization.
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @param studentId student identifier
     * @return the exclusion, if present
     */
    Optional<AuctionBidExclusionEntity> findByOrganizationIdAndAuctionIdAndStudentId(UUID organizationId, UUID auctionId,
            String studentId);
}
