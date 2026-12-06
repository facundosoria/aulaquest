package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.NodeEditLogDtos.EditLogEntry;
import com.utn.tpi.roadmap.entities.NodeEditLogEntity;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.NodeEditLogRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Escritura y lectura del log de edición de nodos (HU-41, CA6, T-41.4).
 * La cantidad de alumnos afectados se calcula al leer, nunca se almacena.
 */
@Service
@RequiredArgsConstructor
public class NodeEditLogService {

    /** Ediciones registradas. */
    private final NodeEditLogRepository logs;

    /** Nodos, para validar el consultado. */
    private final NodeRepository nodes;

    /** Matrículas por cohorte. */
    private final StudentCourseRepository studentCourses;

    /** Nodos superados por estudiante. */
    private final CompletedNodeRepository completedNodes;

    /** Lecturas registradas de nodos de contenido. */
    private final ContentReadingRepository contentReadings;

    /** Intentos cerrados por estudiante. */
    private final XpMovementRepository movements;

    /**
     * Registra una edición. Sin autor o sin cambios no registra nada.
     * @param nodeId nodo editado
     * @param editedBy profesor que editó, o null sin autor
     * @param changedFields campos cambiados
     */
    @Transactional
    public void recordEdit(UUID nodeId, UUID editedBy, List<String> changedFields) {
        if (editedBy == null || changedFields.isEmpty()) {
            return;
        }
        logs.save(NodeEditLogEntity.builder()
                .nodeId(nodeId)
                .editedBy(editedBy)
                .changedFields(NodeEditLogSupport.toJson(changedFields))
                .build());
    }

    /**
     * Log de un nodo con los afectados de cada entrada.
     * @param nodeId nodo consultado
     * @return sus ediciones, la más reciente primero
     */
    @Transactional(readOnly = true)
    public List<EditLogEntry> entries(UUID nodeId) {
        nodes.findById(nodeId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "node.not-found", nodeId));
        long affected = affectedStudents(nodeId);
        return logs.findByNodeIdOrderByEditedAtDesc(nodeId).stream()
                .map(row -> new EditLogEntry(row.getNodeId(), row.getEditedBy(), row.getEditedAt(),
                        NodeEditLogSupport.fromJson(row.getChangedFields()), affected))
                .toList();
    }

    /**
     * Alumnos con progreso en el nodo: matriculados que lo superaron, lo
     * leyeron o cerraron algún intento en él.
     * @param nodeId nodo editado
     * @return cantidad de afectados
     */
    private long affectedStudents(UUID nodeId) {
        UUID cohort = nodes.findById(nodeId).orElseThrow().getSection().getRoadmap().getCourseCohortId();
        Set<UUID> withProgress = new HashSet<>(completedNodes.findStudentIdsByNodeId(nodeId));
        withProgress.addAll(contentReadings.findStudentIdsByNodeId(nodeId));
        withProgress.addAll(movements.findStudentIdsByNodeId(nodeId));
        withProgress.retainAll(new HashSet<>(studentCourses.findStudentIdsByCourseCohortId(cohort)));
        return withProgress.size();
    }
}
