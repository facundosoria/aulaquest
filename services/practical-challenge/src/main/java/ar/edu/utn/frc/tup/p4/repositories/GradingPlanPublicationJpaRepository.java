package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.GradingPlanPublicationEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/** Stable original academic owners, separate from private component results. */
public interface GradingPlanPublicationJpaRepository extends JpaRepository<GradingPlanPublicationEntity, UUID> {

    /**
     * Reads the single immutable original plan publication of an attempt.
     * @param attemptId owning attempt
     * @return original publication, or empty if none exists
     */
    Optional<GradingPlanPublicationEntity> findByAttemptId(String attemptId);
}
