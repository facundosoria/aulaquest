package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.GradingPlanVersionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/** Immutable version lookup; allocation is serialized by the owning challenge. */
public interface GradingPlanVersionJpaRepository extends JpaRepository<GradingPlanVersionEntity, UUID> {
    /**
     * Reads the last allocated challenge-local number.
     * @param challengeId owner
     * @return latest version if configured
     */
    Optional<GradingPlanVersionEntity> findFirstByChallengeIdOrderByVersionDesc(String challengeId);
}
