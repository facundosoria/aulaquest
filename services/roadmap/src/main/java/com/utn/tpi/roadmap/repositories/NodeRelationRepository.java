package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.NodeRelationEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Relaciones informativas entre nodos (HU-65, T-65.5).
 */
public interface NodeRelationRepository extends JpaRepository<NodeRelationEntity, UUID> {

    /**
     * Finds a relation only when its parent roadmap belongs to the current tenant.
     * @param id relation identifier
     * @return the relation when visible
     */
    @Override
    @Query("select relation from NodeRelationEntity relation, RoadmapEntity roadmap "
            + "where relation.roadmapId = roadmap.id and relation.id = :id")
    Optional<NodeRelationEntity> findById(@Param("id") UUID id);

    /**
     * Relaciones vigentes de un roadmap.
     *
     * @param roadmapId roadmap
     * @return las relaciones, en orden de alta
     */
    List<NodeRelationEntity> findByRoadmapIdOrderByCreatedAtAsc(UUID roadmapId);

    // La restricción única de V38 incluye las filas dadas de baja, así que
    // volver a crear una relación borrada es restaurarla.
    /**
     * Fila de un par y un tipo, también dada de baja.
     *
     * @param sourceId nodo origen
     * @param targetId nodo destino
     * @param relationType nombre del tipo, por ejemplo {@code RELATED_TO}
     * @return la fila, vigente o dada de baja
     */
    @Query(value = "SELECT * FROM node_relation WHERE source_id = :sourceId AND target_id = :targetId "
            + "AND relation_type = :relationType", nativeQuery = true)
    Optional<NodeRelationEntity> findIncludingDeleted(@Param("sourceId") UUID sourceId,
                                                      @Param("targetId") UUID targetId,
                                                      @Param("relationType") String relationType);
}
