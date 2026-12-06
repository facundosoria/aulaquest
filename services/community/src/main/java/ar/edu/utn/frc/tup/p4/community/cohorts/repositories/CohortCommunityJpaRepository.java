package ar.edu.utn.frc.tup.p4.community.cohorts.repositories;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Repositorio Spring Data JPA para la comunidad de cohorte.
 */
@Repository
public interface CohortCommunityJpaRepository extends JpaRepository<CohortCommunityEntity, UUID>,
        JpaSpecificationExecutor<CohortCommunityEntity> {

    /**
     * Busca la comunidad asociada a un cohortId.
     *
     * @param cohortId identificador de la cohorte
     * @return un Optional con la comunidad si existe
     */
    Optional<CohortCommunityEntity> findByCohortId(UUID cohortId);

    /**
     * Finds a cohort community scoped to its owner organization.
     * @param cohortId course cohort identifier
     * @param organizationId owning organization
     * @return the community when both identifiers match
     */
    Optional<CohortCommunityEntity> findByCohortIdAndOrganizationId(UUID cohortId, UUID organizationId);

    /**
     * Busca la comunidad y la bloquea hasta el fin de la transaccion, para
     * serializar las altas de moderadores de una misma cohorte.
     *
     * @param cohortId identificador de la cohorte
     * @return un Optional con la comunidad bloqueada si existe
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM CohortCommunityEntity c WHERE c.cohortId = :cohortId")
    Optional<CohortCommunityEntity> findByCohortIdForUpdate(@Param("cohortId") UUID cohortId);
}
