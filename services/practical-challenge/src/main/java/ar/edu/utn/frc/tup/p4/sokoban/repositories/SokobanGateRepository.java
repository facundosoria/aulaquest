package ar.edu.utn.frc.tup.p4.sokoban.repositories;

import ar.edu.utn.frc.tup.p4.sokoban.entities.SokobanGateEntity;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

/**
 * Persistence of the gates of the Sokoban levels.
 */
public interface SokobanGateRepository extends JpaRepository<SokobanGateEntity, UUID> {

    /**
     * Lists the gates of a level in reading order.
     * @param levelId the level identifier
     * @return the gates ordered by row and then column
     */
    List<SokobanGateEntity> findByLevelIdOrderByRowIndexAscColIndexAsc(UUID levelId);

    /**
     * Removes every gate of a level.
     * @param levelId the level identifier
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from SokobanGateEntity g where g.levelId = :levelId")
    void deleteByLevelId(@Param("levelId") UUID levelId);
}
