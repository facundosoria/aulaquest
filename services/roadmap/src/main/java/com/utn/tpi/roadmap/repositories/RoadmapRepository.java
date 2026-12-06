package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.models.ProgressScope;
import com.utn.tpi.roadmap.models.SectionSource;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Roadmaps vigentes.
 */
@SuppressWarnings("PMD.AvoidDuplicateLiterals")
public interface RoadmapRepository extends JpaRepository<RoadmapEntity, UUID> {

    /**
     * Finds a roadmap's organization without tenant filtering.
     * @param roadmapId roadmap id
     * @return persisted organization, if the row exists
     */
    @Query(value = "SELECT CAST(organization_id AS VARCHAR(36)) FROM roadmap WHERE id = :roadmapId",
            nativeQuery = true)
    Optional<String> findOrganizationIdByIdUnscoped(@Param("roadmapId") UUID roadmapId);

    /**
     * Resolves the owner when tenant filtering hides the primary roadmap.
     * @param courseCohortId cohort identifier
     * @return persisted organization, if a primary roadmap exists
     */
    @Query(value = "SELECT CAST(organization_id AS VARCHAR(36)) FROM roadmap WHERE course_cohort_id = :courseCohortId "
            + "AND is_primary = true AND deleted_at IS NULL", nativeQuery = true)
    Optional<String> findOrganizationIdByCourseUnscoped(@Param("courseCohortId") UUID courseCohortId);

    /**
     * Roadmap principal de una cohorte (HT-17): una cohorte puede tener varios
     * roadmaps, pero la base garantiza un solo principal.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return el roadmap principal, si existe
     */
    Optional<RoadmapEntity> findByCourseCohortIdAndPrimaryTrue(UUID courseCohortId);

    /**
     * Todos los roadmaps vigentes de una cohorte, el principal y los demás
     * (HT-17). Para lo que afecta al curso entero, como el archivado.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return los roadmaps de la cohorte; vacío si no tiene
     */
    List<RoadmapEntity> findAllByCourseCohortId(UUID courseCohortId);

    /**
     * Si la cohorte tiene algún roadmap vigente en la organización vinculada.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return true si existe al menos uno
     */
    boolean existsByCourseCohortId(UUID courseCohortId);

    /**
     * Roadmaps vigentes de una cohorte con sus comisiones ya cargadas
     * (T-61.2): se filtran por alumno fuera de la transacción.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return los roadmaps de la cohorte; vacío si no tiene
     */
    @EntityGraph(attributePaths = "groupIds")
    List<RoadmapEntity> findWithGroupsByCourseCohortId(UUID courseCohortId);

    /**
     * Roadmap vigente con sus comisiones ya cargadas (T-61.2).
     * @param id roadmap
     * @return el roadmap, si existe
     */
    @EntityGraph(attributePaths = "groupIds")
    Optional<RoadmapEntity> findWithGroupsById(UUID id);

    /**
     * Roadmaps vigentes de una cohorte en un modo de XP (T-17.3): los COURSE
     * forman el ámbito del curso.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param progressScope modo de XP
     * @return los roadmaps en ese modo; vacío si no hay
     */
    List<RoadmapEntity> findAllByCourseCohortIdAndProgressScope(UUID courseCohortId, ProgressScope progressScope);

    /**
     * Roadmaps no archivados de la cohorte según el origen de sus unidades
     * (T-19.3): el sync toca los {@code COURSE}, nunca los {@code OWN}. Van
     * por id: se bloquean siempre en el mismo orden y no se traban entre sí.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param sectionSource origen de las unidades
     * @return los roadmaps con ese origen, por id; vacío si no hay
     */
    List<RoadmapEntity> findAllByCourseCohortIdAndSectionSourceAndArchivedFalseOrderByIdAsc(
            UUID courseCohortId, SectionSource sectionSource);

    /**
     * Roadmap con bloqueo de escritura hasta el fin de la transacción.
     * Serializa las ediciones de aristas de un mismo curso-cohorte para que dos
     * cambios simultáneos no cierren un ciclo entre los dos.
     * @param id identificador del roadmap
     * @return el roadmap, si existe
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM RoadmapEntity r WHERE r.id = :id")
    Optional<RoadmapEntity> findByIdForUpdate(@Param("id") UUID id);

    /**
     * Principal de la cohorte con bloqueo de escritura hasta el fin de la
     * transacción: serializa la gestión de los roadmaps de un curso (HU-57).
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return el principal, si el curso tiene
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM RoadmapEntity r WHERE r.courseCohortId = :courseCohortId AND r.primary = true")
    Optional<RoadmapEntity> findPrimaryForUpdate(@Param("courseCohortId") UUID courseCohortId);

    /**
     * Si el curso ya tiene un roadmap vigente con ese nombre, sin distinguir
     * mayúsculas (HU-57). Excluye al roadmap que se está renombrando.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param name nombre pedido
     * @param excludedId roadmap a ignorar; null al crear
     * @return true si el nombre ya está en uso
     */
    @Query("SELECT COUNT(r) > 0 FROM RoadmapEntity r WHERE r.courseCohortId = :courseCohortId"
            + " AND LOWER(r.name) = LOWER(:name) AND (:excludedId IS NULL OR r.id <> :excludedId)")
    boolean existsNameInCourse(@Param("courseCohortId") UUID courseCohortId, @Param("name") String name,
                               @Param("excludedId") UUID excludedId);
}
