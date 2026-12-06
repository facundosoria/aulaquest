package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.entities.CourseMentorEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

/**
 * Personaje guía por curso (HU-69, T-69.2).
 */
public interface CourseMentorRepository extends JpaRepository<CourseMentorEntity, UUID> {

    /**
     * Personaje guía vigente del curso, si el profesor ya lo configuró.
     * @param courseCohortId cohorte
     * @return el personaje, si existe
     */
    Optional<CourseMentorEntity> findByCourseCohortId(UUID courseCohortId);

    /**
     * Deja vigente el personaje dado de baja del curso: la restricción única incluye
     * las filas dadas de baja, así que guardar de nuevo restaura la fila.
     * @param organizationId organization owning the mentor
     * @param courseCohortId cohorte
     * @return filas restauradas (0 o 1)
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE course_mentor SET deleted_at = NULL "
            + "WHERE organization_id = :organizationId AND course_cohort_id = :courseCohortId "
            + "AND deleted_at IS NOT NULL", nativeQuery = true)
    int restoreForOrganization(@Param("organizationId") UUID organizationId,
                               @Param("courseCohortId") UUID courseCohortId);

    /**
     * Restores the mentor in the active organization.
     * @param courseCohortId cohort identifier
     * @return affected rows
     */
    default int restore(UUID courseCohortId) {
        return restoreForOrganization(OrganizationContext.requireCurrent(), courseCohortId);
    }
}
