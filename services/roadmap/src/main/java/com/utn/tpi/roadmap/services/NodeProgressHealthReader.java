package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Lee el agregado local de salud en una transacción corta, sin llamadas HTTP. */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class NodeProgressHealthReader {

    /** Roadmaps persistidos. */
    private final RoadmapRepository roadmaps;

    /** Movimientos de nodos completados. */
    private final CompletedNodeRepository completedNodes;

    /** Lecturas de contenido. */
    private final ContentReadingRepository contentReadings;

    /** Fuente del XP según el ámbito. */
    private final XpScopeService xpScopes;

    /** Rachas de actividad. */
    private final StreakService streaks;

    /**
     * Lee el agregado local después de resolver la matrícula.
     * @param ref roadmap resuelto
     * @param studentId alumno
     * @param groupSectionIds secciones permitidas, o null para todas
     * @param studentView aplica visibilidad
     * @param enrollment matrícula resuelta fuera de la transacción
     * @return resumen de salud
     */
    @Transactional(readOnly = true)
    public NodeProgressService.HealthSummary read(RoadmapRef ref, UUID studentId, Set<UUID> groupSectionIds,
                                                  boolean studentView, StudentCourseEntity enrollment) {
        RoadmapEntity roadmap = roadmaps.findById(ref.requireRoadmapId()).orElseThrow(ref::notFound);
        List<NodeEntity> nodes = roadmap.getSections().stream()
                .filter(section -> (!studentView || section.isVisibleToStudent())
                        && (groupSectionIds == null || groupSectionIds.contains(section.getId())))
                .flatMap(section -> section.getNodes().stream())
                .filter(node -> CompletionCountability.isCountable(node, enrollment.isRecoveryPending()))
                .toList();
        int completed = (int) nodes.stream().filter(node -> isCompleted(node, studentId)).count();
        long xp = xpScopes.xpOf(XpScope.of(ref, roadmap), enrollment);
        StreakService.StreakView streak = streaks.view(studentId, ref.courseCohortId());
        return new NodeProgressService.HealthSummary(completed, nodes.size(), xp, enrollment.isRecoveryPending(),
                streak);
    }

    private boolean isCompleted(NodeEntity node, UUID studentId) {
        if (node.getType() == NodeType.CONTENT) {
            return contentReadings.findByStudentIdAndNodeId(studentId, node.getId()).isPresent();
        }
        return completedNodes.existsByStudentIdAndNodeId(studentId, node.getId());
    }
}
