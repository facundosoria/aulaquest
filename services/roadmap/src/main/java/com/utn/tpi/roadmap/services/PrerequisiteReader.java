package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Lectura de los prerrequisitos vigentes de cada nodo, para que las
 * respuestas del editor muestren las aristas que ya existen (HU-13).
 */
@Service
@RequiredArgsConstructor
public class PrerequisiteReader {

    /** Nodos vigentes. */
    private final NodeRepository nodes;

    /** Aristas de prerrequisito entre nodos. */
    private final NodePrerequisiteRepository prerequisites;

    /**
     * Prerrequisitos vigentes de cada nodo, sin orden garantizado.
     * Deja afuera los que apuntan a un nodo dado de baja: la baja de un
     * nodo no da de baja sus aristas.
     * @param nodeIds nodos que exigen los prerrequisitos
     * @return prerrequisitos por nodo; falta la clave si el nodo no tiene
     */
    @Transactional(readOnly = true)
    public Map<UUID, List<UUID>> prerequisitesOf(Collection<UUID> nodeIds) {
        if (nodeIds.isEmpty()) {
            return Map.of();
        }
        List<NodePrerequisiteEntity> edges = prerequisites.findByNodeIdIn(nodeIds);
        Set<UUID> alive = nodes.findAllById(edges.stream()
                        .map(NodePrerequisiteEntity::getPrerequisiteNodeId)
                        .collect(Collectors.toSet())).stream()
                .map(NodeEntity::getId)
                .collect(Collectors.toSet());
        return edges.stream()
                .filter(edge -> alive.contains(edge.getPrerequisiteNodeId()))
                .collect(Collectors.groupingBy(NodePrerequisiteEntity::getNodeId, LinkedHashMap::new,
                        Collectors.mapping(NodePrerequisiteEntity::getPrerequisiteNodeId, Collectors.toList())));
    }

    /**
     * Prerrequisitos vigentes de un nodo.
     * @param nodeId nodo que los exige
     * @return los prerrequisitos; vacía si no tiene
     */
    @Transactional(readOnly = true)
    public List<UUID> prerequisitesOf(UUID nodeId) {
        return prerequisitesOf(List.of(nodeId)).getOrDefault(nodeId, List.of());
    }
}
