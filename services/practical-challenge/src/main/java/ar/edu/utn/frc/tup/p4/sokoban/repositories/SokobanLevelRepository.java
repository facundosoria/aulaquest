package ar.edu.utn.frc.tup.p4.sokoban.repositories;

import ar.edu.utn.frc.tup.p4.sokoban.entities.SokobanLevelEntity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/**
 * Persistence of the Sokoban levels.
 */
public interface SokobanLevelRepository extends JpaRepository<SokobanLevelEntity, UUID> {

    /**
     * Finds the level of a challenge.
     * @param challengeId the challenge identifier
     * @return the level, if configured
     */
    Optional<SokobanLevelEntity> findByChallengeId(String challengeId);
}
