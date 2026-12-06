package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.ChestOrderDrawEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/**
 * Repository interface for managing chest order draw results
 * (US-12004 T01 / Task #12016).
 */
@Repository
public interface ChestOrderDrawRepository extends JpaRepository<ChestOrderDrawEntity, Long> {

    /**
     * Finds the draw result associated with a specific order.
     *
     * @param organizationId organization the order belongs to
     * @param orderId the order identifier
     * @return the draw entity, if found
     */
    Optional<ChestOrderDrawEntity> findByOrganizationIdAndOrderId(UUID organizationId, Long orderId);
}
