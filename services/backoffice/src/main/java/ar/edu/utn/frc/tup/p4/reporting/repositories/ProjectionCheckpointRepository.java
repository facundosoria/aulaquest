package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.reporting.entities.ProjectionCheckpoint;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Positions of the projectors over the ingested events (#305).
 */
@Repository
public interface ProjectionCheckpointRepository extends JpaRepository<ProjectionCheckpoint, String> {

    /**
     * Reads a projector's position and locks it until the transaction ends,
     * so two instances never project the same batch.
     *
     * @param projector the projector name
     * @return the position, empty when the projector never ran
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from ProjectionCheckpoint c where c.projector = :projector")
    Optional<ProjectionCheckpoint> lockByProjector(@Param("projector") String projector);
}
