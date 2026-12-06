package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.NodeEditLogEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/**
 * Ediciones de un nodo, las más recientes primero (HU-41, CA6, T-41.4).
 */
public interface NodeEditLogRepository extends JpaRepository<NodeEditLogEntity, UUID> {

    /**
     * Entradas del log de un nodo, de la más reciente a la más vieja.
     * @param nodeId nodo editado
     * @return sus ediciones en orden inverso
     */
    List<NodeEditLogEntity> findByNodeIdOrderByEditedAtDesc(UUID nodeId);
}
