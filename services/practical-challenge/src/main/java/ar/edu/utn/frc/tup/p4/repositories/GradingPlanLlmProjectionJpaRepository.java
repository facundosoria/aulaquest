package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.GradingPlanLlmProjectionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Exact private prompt bindings, never latest-version fallback. */
public interface GradingPlanLlmProjectionJpaRepository extends JpaRepository<GradingPlanLlmProjectionEntity, UUID> {
    /**
     * Lists the immutable projections in stable item order.
     * @param planVersionId original plan
     * @return bindings without private prompt text
     */
    List<GradingPlanLlmProjectionEntity> findByPlanVersionIdOrderByItemId(UUID planVersionId);

    /**
     * Resolves only the requested item's saved projection.
     * @param planVersionId exact plan
     * @param itemId logical criterion
     * @return original binding
     */
    Optional<GradingPlanLlmProjectionEntity> findByPlanVersionIdAndItemId(UUID planVersionId, String itemId);
}
