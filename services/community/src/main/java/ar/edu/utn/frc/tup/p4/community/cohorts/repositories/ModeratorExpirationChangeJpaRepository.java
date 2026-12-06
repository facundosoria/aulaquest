package ar.edu.utn.frc.tup.p4.community.cohorts.repositories;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.ModeratorExpirationChangeEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Spring Data JPA repository for the changes of moderator expirations.
 */
@Repository
public interface ModeratorExpirationChangeJpaRepository
        extends JpaRepository<ModeratorExpirationChangeEntity, UUID> {

    /**
     * Lists every change of a cohort, oldest first.
     *
     * @param cohortId cohort to list
     * @return the changes of all its assignments
     */
    List<ModeratorExpirationChangeEntity> findByCohortIdOrderByChangedAtAsc(UUID cohortId);
}
