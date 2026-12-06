package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Secciones vigentes.
 */
public interface SectionRepository extends JpaRepository<SectionEntity, UUID> {

    /**
     * Finds a section only when its parent roadmap belongs to the current tenant.
     * @param id section identifier
     * @return the section and its owning roadmap when visible
     */
    @Override
    @Query("select s from SectionEntity s join fetch s.roadmap r where s.id = :id")
    Optional<SectionEntity> findById(@Param("id") UUID id);

    /**
     * Sección con sus nodos ya cargados en una sola consulta (T-06.3): evita
     * depender de que el nodo quede lazy-inicializado en la sesión del que
     * llama, que no siempre existe (ej. un caller en otra transacción).
     * @param id sección
     * @return la sección con sus nodos, si existe
     */
    @Query("select distinct s from SectionEntity s join fetch s.roadmap r left join fetch s.nodes where s.id = :id")
    Optional<SectionEntity> findWithNodesById(@Param("id") UUID id);

    /**
     * Indica si el roadmap ya tiene una sección activa con ese nombre (T-01.1).
     * @param roadmap roadmap
     * @param name nombre a comparar, sin importar mayúsculas
     * @return true si ya existe
     */
    boolean existsByRoadmapAndNameIgnoreCase(RoadmapEntity roadmap, String name);

    /**
     * Igual que {@link #existsByRoadmapAndNameIgnoreCase}, sin contar la indicada.
     * @param roadmap roadmap
     * @param name nombre a comparar, sin importar mayúsculas
     * @param id sección a ignorar
     * @return true si otra ya existe
     */
    boolean existsByRoadmapAndNameIgnoreCaseAndIdNot(RoadmapEntity roadmap, String name, UUID id);

    /**
     * Secciones vigentes del roadmap en orden, para reposicionar (T-01.2).
     * @param roadmap roadmap
     * @return las secciones en orden de posición
     */
    List<SectionEntity> findByRoadmapOrderBySortOrderAsc(RoadmapEntity roadmap);

    /**
     * Secciones dadas de baja ancladas a una sección de Courses (HU-17).
     * La consulta nativa las ve para poder reactivarlas si Courses las vuelve
     * a publicar; {@code @SQLRestriction} las esconde de las consultas normales.
     * @param roadmapId roadmap dueño
     * @param courseSectionId sección de Courses anclada
     * @return las unidades dadas de baja, de la más nueva a la más vieja
     */
    @Query(value = "SELECT * FROM section WHERE roadmap_id = :roadmapId "
            + "AND course_section_id = :courseSectionId AND deleted_at IS NOT NULL "
            + "ORDER BY deleted_at DESC", nativeQuery = true)
    List<SectionEntity> findDeletedByRoadmapAndCourseSectionId(@Param("roadmapId") UUID roadmapId,
                                                               @Param("courseSectionId") UUID courseSectionId);

    /**
     * Subsecciones dadas de baja junto con su unidad o después (T-58.2), para
     * reactivarlas con ella. Las de antes se dieron de baja a mano.
     * @param parentId unidad padre
     * @param since momento de la baja de la unidad
     * @return las zonas a reactivar
     */
    @Query(value = "SELECT * FROM section WHERE parent_section_id = :parentId "
            + "AND deleted_at IS NOT NULL AND deleted_at >= :since", nativeQuery = true)
    List<SectionEntity> findDeletedSubsectionsSince(@Param("parentId") UUID parentId,
                                                    @Param("since") Instant since);
}
