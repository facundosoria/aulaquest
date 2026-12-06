package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.SectionRelationEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Relaciones informativas entre secciones (HU-65, T-65.5).
 */
public interface SectionRelationRepository extends JpaRepository<SectionRelationEntity, UUID> {

    /**
     * Finds a relation only when its parent roadmap belongs to the current tenant.
     * @param id relation identifier
     * @return the relation when visible
     */
    @Override
    @Query("select relation from SectionRelationEntity relation, RoadmapEntity roadmap "
            + "where relation.roadmapId = roadmap.id and relation.id = :id")
    Optional<SectionRelationEntity> findById(@Param("id") UUID id);

    /**
     * Relaciones vigentes de un roadmap.
     *
     * @param roadmapId roadmap
     * @return las relaciones, en orden de alta
     */
    List<SectionRelationEntity> findByRoadmapIdOrderByCreatedAtAsc(UUID roadmapId);

    /**
     * Fila de un par y un tipo, también dada de baja (ver la de nodos).
     *
     * @param sourceId sección origen
     * @param targetId sección destino
     * @param relationType nombre del tipo, por ejemplo {@code PART_OF}
     * @return la fila, vigente o dada de baja
     */
    @Query(value = "SELECT * FROM section_relation WHERE source_id = :sourceId AND target_id = :targetId "
            + "AND relation_type = :relationType", nativeQuery = true)
    Optional<SectionRelationEntity> findIncludingDeleted(@Param("sourceId") UUID sourceId,
                                                         @Param("targetId") UUID targetId,
                                                         @Param("relationType") String relationType);
}
