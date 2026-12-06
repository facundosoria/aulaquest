package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementAdminActionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementAdminActionType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/**
 * Persistence of the administrator's decisions on failed auction settlements
 * (US #8397, Task #8419; decision D2.4).
 */
public interface AuctionSettlementAdminActionRepository
        extends JpaRepository<AuctionSettlementAdminActionEntity, Long> {

    /**
     * Whether a decision of a kind was taken on the auction.
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @param action kind of decision
     * @return {@code true} when at least one exists
     */
    boolean existsByOrganizationIdAndAuctionIdAndAction(UUID organizationId, UUID auctionId,
            AuctionSettlementAdminActionType action);

    /**
     * Lists the decisions taken on an auction.
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @return its decisions, the oldest first
     */
    List<AuctionSettlementAdminActionEntity> findByOrganizationIdAndAuctionIdOrderByIdAsc(UUID organizationId,
            UUID auctionId);
}
