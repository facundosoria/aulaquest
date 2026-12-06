package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.GradingPlanItemEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/**
 * JPA repository of the derived items of a saved grading plan version.
 */
public interface GradingPlanItemJpaRepository extends JpaRepository<GradingPlanItemEntity, UUID> {

    /**
     * Lists the items of one immutable plan version.
     * @param planVersionId the saved plan version
     * @return the items of the version
     */
    List<GradingPlanItemEntity> findByPlanVersionId(UUID planVersionId);
}
