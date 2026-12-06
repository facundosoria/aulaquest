package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.entities.BadgeEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Insignias del catálogo.
 */
public interface BadgeRepository extends JpaRepository<BadgeEntity, UUID> {

    /**
     * Insignias vigentes que se ganan con alguno de esos nodos.
     * @param nodeIds nodos
     * @return las insignias, sin las dadas de baja
     */
    List<BadgeEntity> findByNodeIdIn(Collection<UUID> nodeIds);

    /**
     * Insignias vigentes de una cohorte: las del sistema más las propias.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return las insignias, sin las dadas de baja
     */
    default List<BadgeEntity> findByCourseCohortIdIsNullOrCourseCohortId(UUID courseCohortId) {
        return findVisibleForOrganization(OrganizationContext.requireCurrent(), courseCohortId);
    }

    /**
     * Insignias que la cohorte otorga y muestra: vigentes, sin las del sistema
     * que el profesor apagó. Las evalúa el otorgamiento y las ve el alumno
     * como pendientes; lo ganado de una apagada va por otro camino.
     * @param organizationId organización actual
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return las insignias activas
     */
    @Query(value = "SELECT b.* FROM badge b WHERE b.deleted_at IS NULL "
            + "AND (b.organization_id IS NULL OR b.organization_id = :organizationId) "
            + "AND (b.course_cohort_id IS NULL OR b.course_cohort_id = :courseCohortId) "
            + "AND b.id NOT IN (SELECT e.badge_id FROM course_badge_exclusion e "
            + "WHERE e.organization_id = :organizationId AND e.course_cohort_id = :courseCohortId)",
            nativeQuery = true)
    List<BadgeEntity> findActiveForOrganization(@Param("organizationId") UUID organizationId,
                                                @Param("courseCohortId") UUID courseCohortId);

    /**
     * Insignias globales and those owned by the requested organization and cohort.
     * @param organizationId current organization
     * @param courseCohortId requested cohort
     * @return visible badges without cross-organization rows
     */
    @Query("SELECT b FROM BadgeEntity b WHERE (b.organizationId IS NULL OR b.organizationId = :organizationId) "
            + "AND (b.courseCohortId IS NULL OR b.courseCohortId = :courseCohortId)")
    List<BadgeEntity> findVisibleForOrganization(@Param("organizationId") UUID organizationId,
                                                 @Param("courseCohortId") UUID courseCohortId);

    /** Loads requested visible badges even when logically deleted.
     * @param ids badge ids
     * @param organizationId current organization
     * @param courseCohortId current cohort
     * @return matching badges, active or deleted
     */
    @Query(value = "SELECT * FROM badge WHERE id IN (:ids) "
            + "AND (organization_id IS NULL OR organization_id = :organizationId) "
            + "AND (course_cohort_id IS NULL OR course_cohort_id = :courseCohortId)",
            nativeQuery = true)
    List<BadgeEntity> findAllByIdIncludingDeletedForOrganizationAndCourse(
            @Param("ids") Collection<UUID> ids,
            @Param("organizationId") UUID organizationId,
            @Param("courseCohortId") UUID courseCohortId);
}
