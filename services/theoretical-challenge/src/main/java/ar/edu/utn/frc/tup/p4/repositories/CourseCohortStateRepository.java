package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CourseCohortStateEntity;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

/**
 * HU51 (CI-54): las cohortes que Cursos archivo, proyectadas desde {@code courses.events}.
 */
public interface CourseCohortStateRepository
        extends NoDeleteRepository<CourseCohortStateEntity, CourseCohortStateEntity.Key> {

    /**
     * Si la cohorte esta archivada para una organizacion.
     *
     * @param courseCohortId la cohorte
     * @param organizationId HU112: the organization the archive was projected for
     * @return {@code true} si llego su archivado y la fila no se dio de baja
     */
    boolean existsByCourseCohortIdAndOrganizationIdAndDeletedAtIsNull(UUID courseCohortId, UUID organizationId);

    /**
     * HU112 - The organizations of the contents bound to a cohort. Logically deleted rows count too: the cohort
     * belongs to its organization whatever happened to the content.
     *
     * @param courseCohortId the cohort
     * @return the distinct organizations, normally one
     */
    @Query("select distinct c.organizationId from ContentEntity c where c.courseCohortId = :cohort")
    List<UUID> findContentOrganizations(@Param("cohort") UUID courseCohortId);

    /**
     * HU112 - The organizations of the bank questions created in a cohort (HU111).
     *
     * @param courseCohortId the cohort
     * @return the distinct organizations, normally one
     */
    @Query("select distinct i.organizationId from ItemEntity i where i.courseCohortId = :cohort")
    List<UUID> findItemOrganizations(@Param("cohort") UUID courseCohortId);
}
