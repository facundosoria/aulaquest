package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.IntegrityContactEntity;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

/** HU117: persistencia de contactos con el alumno, sin operaciones de borrado fisico. */
public interface IntegrityContactRepository extends NoDeleteRepository<IntegrityContactEntity, UUID> {

    /**
     * HU117: el historial de una alerta, de lo mas viejo a lo mas nuevo. Los contactos dados de baja no se leen.
     * @param flagId alerta cuyo historial se pide
     * @return los contactos activos, en orden cronologico
     */
    List<IntegrityContactEntity> findByFlagIdAndDeletedAtIsNullOrderByCreatedAtAscIdAsc(UUID flagId);

    /**
     * Finds contact history for an active flag in the caller organization.
     * @param flagId flag identifier
     * @param organizationId owning organization identifier
     * @return active contacts in chronological order
     */
    @Query("select c from IntegrityContactEntity c join IntegrityFlagEntity f on f.id = c.flagId "
            + "join EvaluationEntity e on e.id = f.evaluationId join ContentEntity content on content.id = e.contentId "
            + "where f.id = :flagId and content.organizationId = :organizationId "
            + "and e.deletedAt is null and content.deletedAt is null and f.deletedAt is null and c.deletedAt is null "
            + "order by c.createdAt asc, c.id asc")
    List<IntegrityContactEntity> findByFlagIdAndOrganizationIdAndDeletedAtIsNullOrderByCreatedAtAscIdAsc(
            @Param("flagId") UUID flagId, @Param("organizationId") UUID organizationId);
}
