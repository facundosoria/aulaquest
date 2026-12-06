package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GraphDtos.PrerequisiteResponse;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Escritura de aristas de prerrequisito (HU-01, T-01.3).
 * El ciclo lo decide {@link PrerequisiteGraphService}; acá solo se
 * valida y se persiste, siempre en una transacción sin efectos parciales.
 */
@Service
@RequiredArgsConstructor
public class PrerequisiteEditor {

    /** Roadmaps, para serializar por cohorte. */
    private final RoadmapRepository roadmaps;

    /** Nodos vigentes. */
    private final NodeRepository nodes;

    /** Aristas de prerrequisito entre nodos. */
    private final NodePrerequisiteRepository prerequisites;

    /** Único lugar que decide si una arista cierra un ciclo (P-01). */
    private final PrerequisiteGraphService graph;

    /** Un nodo opcional o de recuperación no bloquea, y una recuperación no exige nada. */
    private final RuleLeafEligibility ruleLeaves;

    /**
     * Agrega una arista: 400 si no es del roadmap o ya existe, 409 si
     * cierra un ciclo (incluido el autociclo).
     * @param nodeId nodo que exige el prerrequisito
     * @param prerequisiteNodeId prerrequisito
     * @return la arista creada o restaurada
     */
    @Transactional
    public PrerequisiteResponse addPrerequisite(UUID nodeId, UUID prerequisiteNodeId) {
        NodeEntity node = editableNode(nodeId);
        UUID roadmapId = node.getSection().getRoadmap().getId();
        roadmaps.findByIdForUpdate(roadmapId);
        // Recién con el lock: mientras esperaba, otra transacción
        // pudo convertirlo en recuperación.
        ruleLeaves.requireNotRecoveryOwner(node);
        requireInRoadmap(nodeId, prerequisiteNodeId, roadmapId);
        ruleLeaves.requireBlockable(nodes.findById(prerequisiteNodeId)
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST,
                        "node.prerequisite-invalid", nodeId, prerequisiteNodeId)), nodeId);
        Map<UUID, NodePrerequisiteEntity> stored = storedEdges(nodeId);
        NodePrerequisiteEntity edge = stored.get(prerequisiteNodeId);
        if (edge != null && edge.getDeletedAt() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "node.prerequisite-duplicate", nodeId, prerequisiteNodeId);
        }
        graph.assertNoCycle(nodeId, List.of(prerequisiteNodeId));
        NodePrerequisiteEntity saved;
        if (edge != null) {
            edge.softRestore();
            saved = prerequisites.save(edge);
        } else {
            saved = prerequisites.save(newEdge(nodeId, prerequisiteNodeId));
        }
        return new PrerequisiteResponse(saved.getId(), nodeId, prerequisiteNodeId);
    }

    /**
     * Deja vigentes solo las aristas pedidas: conserva, da de baja o agrega.
     * Restaura las dadas de baja antes: la restricción única las incluye.
     * @param nodeId nodo que exige los prerrequisitos
     * @param wanted prerrequisitos que tienen que quedar vigentes
     */
    @Transactional
    public void replacePrerequisites(UUID nodeId, Set<UUID> wanted) {
        Map<UUID, NodePrerequisiteEntity> stored = storedEdges(nodeId);
        stored.forEach((prerequisiteId, edge) -> {
            boolean active = edge.getDeletedAt() == null;
            if (!wanted.contains(prerequisiteId)) {
                edge.setDeletedWithSectionId(null);
            }
            if (wanted.contains(prerequisiteId) && !active) {
                edge.softRestore();
            } else if (!wanted.contains(prerequisiteId) && active) {
                edge.softDelete();
            }
        });
        wanted.stream()
                .filter(prerequisiteId -> !stored.containsKey(prerequisiteId))
                .forEach(prerequisiteId -> prerequisites.save(newEdge(nodeId, prerequisiteId)));
    }

    /**
     * Da de baja las aristas que tocan alguno de los nodos dados, en cualquiera
     * de sus dos extremos: la baja de un nodo se lleva lo que lo exigía.
     * @param nodeIds nodos que se van
     */
    @Transactional
    public void giveUpTouching(Collection<UUID> nodeIds) {
        giveUpTouching(nodeIds, null, Instant.now());
    }

    /**
     * Baja coordinada con una sección para distinguirla de bajas anteriores.
     * @param nodeIds nodos que se van
     * @param originSectionId sección de origen; null indica baja manual
     * @param deletedAt instante compartido de la operación
     */
    @Transactional
    public void giveUpTouching(Collection<UUID> nodeIds, UUID originSectionId, Instant deletedAt) {
        if (nodeIds == null || nodeIds.isEmpty()) {
            return;
        }
        prerequisites.findActiveTouching(nodeIds).forEach(edge -> {
            if (originSectionId == null) {
                edge.softDelete(deletedAt);
            } else {
                edge.softDeleteWithSection(originSectionId, deletedAt);
            }
        });
    }

    /**
     * Exige que el prerrequisito sea del mismo roadmap (T-01.3, T-13.1).
     * @param nodeId nodo que exige
     * @param prerequisiteId prerrequisito propuesto
     * @param roadmapId identificador del roadmap
     */
    public void requireInRoadmap(UUID nodeId, UUID prerequisiteId, UUID roadmapId) {
        boolean inRoadmap = nodes.findById(prerequisiteId)
                .map(prerequisite -> roadmapId.equals(prerequisite.getSection().getRoadmap().getId()))
                .orElse(false);
        if (!inRoadmap) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "node.prerequisite-invalid", nodeId, prerequisiteId);
        }
    }

    /**
     * Nodo editable: existe y su curso no está archivado (RF-CUR-09).
     * @param nodeId nodo
     * @return el nodo
     */
    private NodeEntity editableNode(UUID nodeId) {
        NodeEntity node = nodes.findById(nodeId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "node.not-found", nodeId));
        if (node.getSection().getRoadmap().isArchived()) {
            throw new ApiException(HttpStatus.CONFLICT, "course.archived",
                    node.getSection().getRoadmap().getCourseCohortId());
        }
        return node;
    }

    /**
     * Aristas del nodo, también las dadas de baja (para restaurar).
     * @param nodeId nodo
     * @return aristas por prerrequisito
     */
    private Map<UUID, NodePrerequisiteEntity> storedEdges(UUID nodeId) {
        return prerequisites.findAllIncludingDeletedByNodeId(nodeId).stream()
                .collect(Collectors.toMap(NodePrerequisiteEntity::getPrerequisiteNodeId, Function.identity()));
    }

    /**
     * Arma una arista nueva.
     * @param nodeId nodo que exige
     * @param prerequisiteId prerrequisito
     * @return la arista sin guardar
     */
    private static NodePrerequisiteEntity newEdge(UUID nodeId, UUID prerequisiteId) {
        NodePrerequisiteEntity edge = new NodePrerequisiteEntity();
        edge.setNodeId(nodeId);
        edge.setPrerequisiteNodeId(prerequisiteId);
        return edge;
    }
}
