package com.utn.tpi.roadmap.graph.repositories;

import com.utn.tpi.roadmap.graph.model.GraphSection;
import org.springframework.data.neo4j.repository.Neo4jRepository;
import org.springframework.data.neo4j.repository.query.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

/**
 * Secciones del roadmap en Neo4j, con sus nodos y reglas.
 */
public interface GraphSectionRepository extends Neo4jRepository<GraphSection, UUID> {

    /**
     * Secciones que exige la regla de una sección (HU-58), en cualquier grupo.
     *
     * @param sectionId sección cuya regla se recorre
     * @return las secciones requeridas, sin bajas lógicas
     */
    @Query("""
            MATCH (:Section {id: $sectionId})-[:UNLOCKED_BY]->(:Rule)-[ops:HAS_OPERAND*1..]->(required:Section)
            WHERE required.deletedAt IS NULL AND all(op IN ops WHERE op.deletedAt IS NULL)
            RETURN DISTINCT required
            ORDER BY required.sortOrder""")
    List<GraphSection> findRequirementsOf(@Param("sectionId") UUID sectionId);
}
