package ar.edu.utn.frc.tup.p4.vpcr.repositories;

import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewChallengeEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;
import java.util.Optional;

/** Repository for VPCR authoring aggregates. */
public interface ReviewChallengeJpaRepository extends JpaRepository<ReviewChallengeEntity, UUID> {
    /**
     * Finds content by its practical challenge.
     * @param challengeId practical challenge identifier
     * @return matching content, if present
     */
    Optional<ReviewChallengeEntity> findByChallengeId(String challengeId);
}
