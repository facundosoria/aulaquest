package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.GradingRecalculationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingRecalculationItemKey;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/** Attempt outcomes of the bulk grade recalculations (V111). */
public interface GradingRecalculationItemJpaRepository
        extends JpaRepository<GradingRecalculationItemEntity, GradingRecalculationItemKey> {

    /**
     * Lists the outcomes of one recalculation in attempt order.
     * @param recalculationId the recalculation
     * @return the outcomes
     */
    List<GradingRecalculationItemEntity> findByKeyRecalculationIdOrderByKeyAttemptId(UUID recalculationId);
}
