package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Aristas de prerrequisito entre nodos (HU-02, mínimo para el gate de HU-15).
 */
public interface NodePrerequisiteRepository extends JpaRepository<NodePrerequisiteEntity, UUID> {

    /**
     * Prerrequisitos de un nodo.
     * @param nodeId nodo que los exige
     * @return las aristas encontradas
     */
    List<NodePrerequisiteEntity> findByNodeId(UUID nodeId);

    /**
     * Prerrequisitos de varios nodos en una sola consulta (roadmap completo).
     * @param nodeIds nodos que los exigen
     * @return las aristas encontradas
     */
    List<NodePrerequisiteEntity> findByNodeIdIn(Collection<UUID> nodeIds);

    /**
     * Aristas que tienen a este nodo como prerrequisito, es decir los nodos
     * que podrían desbloquearse al superarlo (T-03.3).
     * @param prerequisiteNodeId nodo exigido como prerrequisito
     * @return las aristas encontradas
     */
    List<NodePrerequisiteEntity> findByPrerequisiteNodeId(UUID prerequisiteNodeId);

    /**
     * Todas las aristas de un nodo, también las dadas de baja.
     * Sirve para restaurar una: la restricción única de la tabla
     * incluye las dadas de baja, así que no se puede insertar de nuevo.
     * @param nodeId nodo que exige los prerrequisitos
     * @return las aristas vigentes y las dadas de baja
     */
    @Query(value = "SELECT * FROM node_prerequisite WHERE node_id = :nodeId", nativeQuery = true)
    List<NodePrerequisiteEntity> findAllIncludingDeletedByNodeId(@Param("nodeId") UUID nodeId);

    /**
     * Aristas vigentes que tocan alguno de los nodos dados, en cualquiera de
     * sus dos extremos (HU-17): dan de baja con la unidad que se va.
     * @param nodeIds nodos de la unidad dada de baja
     * @return las aristas vigentes que los tocan, incluida la de baja lógica
     *         de la unidad
     */
    @Query(value = "SELECT * FROM node_prerequisite WHERE deleted_at IS NULL "
            + "AND (node_id IN (:nodeIds) OR prerequisite_node_id IN (:nodeIds))", nativeQuery = true)
    List<NodePrerequisiteEntity> findActiveTouching(@Param("nodeIds") Collection<UUID> nodeIds);

    /**
     * Historial de aristas dadas de baja que tocan los nodos indicados.
     * No determina cuáles son elegibles para restauración automática.
     * @param nodeIds nodos de la unidad reactivada
     * @return las aristas dadas de baja que los tocan
     */
    @Query(value = "SELECT * FROM node_prerequisite WHERE deleted_at IS NOT NULL "
            + "AND (node_id IN (:nodeIds) OR prerequisite_node_id IN (:nodeIds))", nativeQuery = true)
    List<NodePrerequisiteEntity> findDeletedTouching(@Param("nodeIds") Collection<UUID> nodeIds);

    /**
     * Bajas coordinadas pendientes cuyos dos nodos ya están activos.
     * @param nodeIds nodos recién restaurados
     * @return aristas que pueden volver sin anticiparse al otro extremo
     */
    @Query(value = "SELECT p.* FROM node_prerequisite p WHERE p.deleted_at IS NOT NULL "
            + "AND p.deleted_with_section_id IS NOT NULL "
            + "AND (p.node_id IN (:nodeIds) OR p.prerequisite_node_id IN (:nodeIds)) "
            + "AND EXISTS (SELECT 1 FROM node n WHERE n.id = p.node_id AND n.deleted_at IS NULL) "
            + "AND EXISTS (SELECT 1 FROM node n WHERE n.id = p.prerequisite_node_id AND n.deleted_at IS NULL)",
            nativeQuery = true)
    List<NodePrerequisiteEntity> findRestorableTouching(@Param("nodeIds") Collection<UUID> nodeIds);
}
