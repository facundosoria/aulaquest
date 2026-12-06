package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import com.utn.tpi.roadmap.entities.CourseSettingsEntity;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.CourseSettingsRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.services.groups.GroupAccessService;
import com.utn.tpi.roadmap.services.groups.UnitAccess;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Servicio encargado de calcular y publicar la disponibilidad de desafíos obligatorios
 * y opcionales para el estado de salud del estudiante (HU-252, Tema 11).
 */
@Service
@Slf4j
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class MandatoryAvailabilityService {

    /** Repositorio de roadmaps. */
    private final RoadmapRepository roadmaps;

    /** Ajustes por cohorte (múltiples roadmaps). */
    private final CourseSettingsRepository courseSettings;

    /** Nodos superados por estudiante. */
    private final CompletedNodeRepository completedNodes;

    /** Evaluador de desbloqueo y restricciones de nodos. */
    private final GateEvaluator evaluator;

    /** Restricciones de comisión y ventanas de fecha. */
    private final GroupAccessService groupAccess;

    /** Persistencia transaccional del estado y su evento. */
    private final MandatoryAvailabilityWriter writer;

    /** Excepciones vivas del alumno para este cálculo. */
    private final StudentExceptionReader exceptions;

    /**
     * Conteo de desafíos para disponibilidad.
     *
     * @param mandatoryCompletedCount desafíos obligatorios completados
     * @param mandatoryAvailableCount desafíos obligatorios disponibles
     * @param optionalAvailableCount desafíos opcionales disponibles
     */
    public record AvailabilityCounts(
            int mandatoryCompletedCount,
            int mandatoryAvailableCount,
            int optionalAvailableCount
    ) {
    }

    /**
     * Acumulador mutable para el conteo de disponibilidad.
     */
    private static final class AvailabilityAccumulator {
        /** Obligatorios completados acumulados. */
        private int mandatoryCompleted;

        /** Obligatorios disponibles acumulados. */
        private int mandatoryAvailable;

        /** Opcionales disponibles acumulados. */
        private int optionalAvailable;

        /** Nodos ya procesados. */
        private final Set<UUID> seenNodeIds = new HashSet<>();

        private AvailabilityCounts toCounts() {
            return new AvailabilityCounts(mandatoryCompleted, mandatoryAvailable, optionalAvailable);
        }
    }

    /**
     * Calcula los contadores de desafíos obligatorios y opcionales para un estudiante en una cohorte.
     *
     * @param courseCohortId cohorte escolar
     * @param studentId estudiante
     * @return contadores calculados
     */
    @Transactional(readOnly = true)
    public AvailabilityCounts calculate(UUID courseCohortId, UUID studentId) {
        List<RoadmapEntity> candidateRoadmaps = resolveCandidateRoadmaps(courseCohortId);
        if (candidateRoadmaps.isEmpty()) {
            return new AvailabilityCounts(0, 0, 0);
        }

        Map<UUID, UnitAccess> accessBySection = new HashMap<>();
        GateEvaluator.Context context = buildEvaluationContext(courseCohortId, studentId, accessBySection)
                .withStudentExceptions(exceptions.forNodes(courseCohortId, studentId,
                        candidateRoadmaps.stream().flatMap(roadmap -> roadmap.getSections().stream())
                                .flatMap(section -> section.getNodes().stream()).map(NodeEntity::getId).toList()));
        AvailabilityAccumulator acc = new AvailabilityAccumulator();
        Set<UUID> completedNodeIds = new HashSet<>(completedNodes.findNodeIdsByStudentId(studentId));

        for (RoadmapEntity roadmap : candidateRoadmaps) {
            accumulateRoadmap(acc, roadmap, courseCohortId, studentId, context, completedNodeIds, accessBySection);
        }

        return acc.toCounts();
    }

    private List<RoadmapEntity> resolveCandidateRoadmaps(UUID courseCohortId) {
        boolean multipleAllowed = courseSettings.findById(courseCohortId)
                .map(CourseSettingsEntity::isMultipleRoadmapsAllowed)
                .orElse(false);

        if (multipleAllowed) {
            return roadmaps.findAllByCourseCohortId(courseCohortId).stream()
                    .filter(r -> !r.isArchived())
                    .toList();
        }
        return roadmaps.findByCourseCohortIdAndPrimaryTrue(courseCohortId)
                .filter(r -> !r.isArchived())
                .map(List::of)
                .orElseGet(List::of);
    }

    /**
     * Contexto del evaluador para disponibilidad. La disponibilidad es
     * independiente de las vidas: se inyecta una vida libre para que el gate no
     * bloquee por {@code NO_LIVES}. El desafío de recuperación se filtra antes
     * por {@link LivesPolicy#RECOVERY}.
     *
     * @param courseCohortId cohorte
     * @param studentId estudiante
     * @param accessBySection caché de acceso por sección
     * @return contexto del evaluador
     */
    private GateEvaluator.Context buildEvaluationContext(UUID courseCohortId, UUID studentId,
                                                         Map<UUID, UnitAccess> accessBySection) {
        return new GateEvaluator.Context(
                false,
                true,
                () -> new StudentLives(courseCohortId, studentId, 1, 0),
                node -> resolveUnitAccess(courseCohortId, studentId, node, accessBySection)
        );
    }

    private UnitAccess resolveUnitAccess(UUID courseCohortId, UUID studentId, NodeEntity node,
                                         Map<UUID, UnitAccess> accessBySection) {
        if (node.getSection() == null || node.getSection().getCourseSectionId() == null) {
            return UnitAccess.ALLOWED;
        }
        UUID courseSectionId = node.getSection().getCourseSectionId();
        // Una consulta a Courses por unidad, no por cada nodo de la unidad. Si
        // Courses no responde, la excepción sube y el alumno no emite nada:
        // asumir acceso inflaría el conteo que consume Tema 11.
        return accessBySection.computeIfAbsent(courseSectionId, sectionId ->
                groupAccess.accessIncludingDates(courseCohortId, studentId, sectionId, null));
    }

    private void accumulateRoadmap(AvailabilityAccumulator acc, RoadmapEntity roadmap,
                                   UUID courseCohortId, UUID studentId, GateEvaluator.Context context,
                                   Set<UUID> completedNodeIds, Map<UUID, UnitAccess> accessBySection) {
        for (SectionEntity section : roadmap.getSections()) {
            if (section.isVisibleToStudent()) {
                accumulateSection(acc, section, courseCohortId, studentId, context, completedNodeIds,
                        accessBySection);
            }
        }
    }

    private void accumulateSection(AvailabilityAccumulator acc, SectionEntity section,
                                   UUID courseCohortId, UUID studentId, GateEvaluator.Context context,
                                   Set<UUID> completedNodeIds, Map<UUID, UnitAccess> accessBySection) {
        for (NodeEntity node : section.getNodes()) {
            if (isCountableChallenge(node) && acc.seenNodeIds.add(node.getId())) {
                accumulateNode(acc, node, courseCohortId, studentId, context, completedNodeIds, accessBySection);
            }
        }
    }

    private void accumulateNode(AvailabilityAccumulator acc, NodeEntity node,
                                UUID courseCohortId, UUID studentId, GateEvaluator.Context context,
                                Set<UUID> completedNodeIds, Map<UUID, UnitAccess> accessBySection) {
        boolean completed = completedNodeIds.contains(node.getId());
        // Fuera de la ventana de la sección o del nodo no cuenta como disponible.
        // Lo ya completado se contó antes: cerrar la ventana no lo borra.
        if (!completed && !context.withinAvailabilityWindow(node)) {
            return;
        }
        // Una sección que Courses no reconoce deja el nodo sin resolver. No se
        // cuenta como disponible: el gate real responde 403 y Tema 11 recibiría
        // un desafío que el alumno no puede iniciar. Los completados no dependen
        // de ese acceso, pero la consulta se hace igual para fallar cerrado si
        // Courses no responde.
        if (resolveUnitAccess(courseCohortId, studentId, node, accessBySection) == UnitAccess.UNRESOLVED
                && !completed) {
            return;
        }
        if (completed) {
            if (node.isMandatory()) {
                acc.mandatoryCompleted++;
                acc.mandatoryAvailable++;
            } else {
                acc.optionalAvailable++;
            }
            return;
        }
        GateEvaluation decision = evaluator.evaluate(node, studentId, context);
        if (decision.eligible()) {
            if (node.isMandatory()) {
                acc.mandatoryAvailable++;
            } else {
                acc.optionalAvailable++;
            }
        }
    }

    /**
     * Verifica si hubo cambios en la disponibilidad y, si cambió, persiste y
     * encola el evento. La escritura corre en una transacción propia
     * ({@code REQUIRES_NEW}) que bloquea la fila antes de calcular; si dos
     * recálculos crean la fila a la vez, el unique de la tabla hace fallar a
     * uno y se reintenta una vez con una transacción nueva para leer la fila
     * ganadora, recalcular y emitir solo si los contadores cambiaron.
     *
     * @param courseCohortId cohorte escolar
     * @param studentId estudiante
     */
    public void checkAndEmit(UUID courseCohortId, UUID studentId) {
        try {
            writer.write(courseCohortId, studentId, () -> calculate(courseCohortId, studentId));
        } catch (DataIntegrityViolationException ex) {
            if (!MandatoryAvailabilityWriter.isAvailabilityConstraintViolation(ex)) {
                throw ex;
            }
            log.warn("Carrera al crear disponibilidad para estudiante {} en cohorte {}; reintentando",
                    studentId, courseCohortId);
            writer.write(courseCohortId, studentId, () -> calculate(courseCohortId, studentId));
        }
    }

    private static boolean isCountableChallenge(NodeEntity node) {
        if (node.getType().isBoundary() || node.getType() == NodeType.CONTENT || node.getChallengeId() == null) {
            return false;
        }
        if (node.isChallengeUnavailable() || !node.isAvailable() || !node.isChallengePublished()) {
            return false;
        }
        return node.getLivesPolicy() != LivesPolicy.RECOVERY;
    }
}
