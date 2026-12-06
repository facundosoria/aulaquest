package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.ReferenceSolutionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;

/** Private snapshots used by authoring and the trusted tutor supply path. */
public interface ReferenceSolutionJpaRepository extends JpaRepository<ReferenceSolutionEntity, UUID> {
    /**
     * Retrieves the last confirmation without changing earlier revisions.
     * @param challengeId owning challenge
     * @return latest revision, if configured
     */
    Optional<ReferenceSolutionEntity> findFirstByChallengeIdOrderByRevisionNumberDesc(String challengeId);
}
