package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidAttemptEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidAttemptStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/** Persistence access to idempotent auction bid attempts. */
public interface AuctionBidAttemptRepository extends JpaRepository<AuctionBidAttemptEntity, Long> {

    /**
     * Finds a request by its idempotency scope inside an organization.
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @param studentId requesting student
     * @param idempotencyKey client key
     * @return the existing request, if any
     */
    Optional<AuctionBidAttemptEntity> findByOrganizationIdAndAuctionIdAndStudentIdAndIdempotencyKey(
            UUID organizationId, UUID auctionId, String studentId, String idempotencyKey);

    /**
     * Finds the student's in-flight request for an auction of an organization.
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @param studentId requesting student
     * @param status request status
     * @return the matching request, if any
     */
    Optional<AuctionBidAttemptEntity> findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(
            UUID organizationId, UUID auctionId, String studentId, AuctionBidAttemptStatus status);

    /**
     * Tells whether any request of the auction is still waiting for Accounting.
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @param status request status
     * @return true when at least one request has that status
     */
    boolean existsByOrganizationIdAndAuctionIdAndStatus(UUID organizationId, UUID auctionId,
            AuctionBidAttemptStatus status);
}
