package com.utn.tpi.roadmap.graph.repositories;

import com.utn.tpi.roadmap.graph.model.GraphNode;
import org.springframework.data.neo4j.repository.Neo4jRepository;
import org.springframework.data.neo4j.repository.query.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

/**
 * Nodos del roadmap en Neo4j y los recorridos de sus reglas (T-16.4).
 */
public interface GraphNodeRepository extends Neo4jRepository<GraphNode, UUID> {

    /**
     * Nodos que exige la regla de un nodo, en cualquier grupo del árbol.
     *
     * @param nodeId nodo cuya regla se recorre
     * @return los nodos requeridos, sin bajas lógicas
     */
    @Query("""
            MATCH (:Node {id: $nodeId})-[:UNLOCKED_BY]->(:Rule)-[ops:HAS_OPERAND*1..]->(required:Node)
            WHERE required.deletedAt IS NULL AND all(op IN ops WHERE op.deletedAt IS NULL)
            RETURN DISTINCT required
            ORDER BY required.sortOrder""")
    List<GraphNode> findRequirementsOf(@Param("nodeId") UUID nodeId);

    /**
     * Nodos cuya regla menciona a un nodo: lo que puede destrabar.
     *
     * @param nodeId nodo requerido
     * @return los nodos que lo exigen, sin bajas lógicas
     */
    @Query("""
            MATCH (:Node {id: $nodeId})<-[ops:HAS_OPERAND*1..]-(:Rule)<-[:UNLOCKED_BY]-(unlocked:Node)
            WHERE unlocked.deletedAt IS NULL AND all(op IN ops WHERE op.deletedAt IS NULL)
            RETURN DISTINCT unlocked
            ORDER BY unlocked.sortOrder""")
    List<GraphNode> findUnlockedBy(@Param("nodeId") UUID nodeId);
}
