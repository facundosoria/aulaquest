package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import com.utn.tpi.roadmap.dtos.ProgressDtos.CohortProgressPage;
import com.utn.tpi.roadmap.dtos.ProgressDtos.MissingRule;
import com.utn.tpi.roadmap.dtos.ProgressDtos.NodeProgressView;
import com.utn.tpi.roadmap.dtos.ProgressDtos.StudentProgress;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.NodeBlockReason;
import com.utn.tpi.roadmap.models.NodeStatus;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.rules.RuleGap;
import com.utn.tpi.roadmap.services.rulecache.RuleReads;
import com.utn.tpi.roadmap.services.groups.UnitAccess;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Progreso general del alumno: XP, vidas vigentes (Inventario, HT-03) y el
 * estado de cada nodo con su motivo de bloqueo (HU-14, T-14.1).
 * El motivo sale de {@link GateEvaluator}, el mismo que usa el gate de HU-15,
 * con restricciones de Courses resueltas por lote. Para contenido aplica la
 * variante de lectura, igual que {@code ProgressService#markAsRead}.
 */
@Service
@RequiredArgsConstructor
public class NodeProgressService {

    /** Roadmap de la cohorte. */
    private final RoadmapRepository roadmaps;

    /** Matrícula activa con fallback pull contra Courses (HU-48, T9). */
    private final EnrollmentResolver enrollmentResolver;

    /** Nodos superados. */
    private final CompletedNodeRepository completedNodes;

    /** Lecturas de contenido registradas. */
    private final ContentReadingRepository contentReadings;

    /** Movimientos de XP: un intento cerrado también deja el nodo reabrible. */
    private final XpMovementRepository movements;

    /** Reglas del gate, compartidas con {@link GateService}. */
    private final GateEvaluator evaluator;

    /** Puerto de vidas implementado por T-03.2; el servicio no conoce HTTP. */
    private final InventoryClient inventory;

    /** Matrículas activas, para paginar el progreso de la cohorte (#134). */
    private final StudentCourseRepository studentCourses;

    /** Racha de días con actividad (HU-73, T-73.2). */
    private final StreakService streaks;

    /** XP del ámbito de la ruta: curso o roadmap propio (T-17.3). */
    private final XpScopeService xpScopes;

    /** Agregado local de salud, transaccional tras resolver matrículas remotas. */
    private final NodeProgressHealthReader healthReader;

    /** Unidad de cada zona, para nombrarla en lo que falta (T-58.2). */
    private final RuleReads ruleReads;

    /** Transacción corta para la lectura local, sin esperas a otros servicios. */
    private final TransactionTemplate transactions;

    /** Si el próximo intento de un nodo común arriesga una vida, según el Motor (#438). */
    private final FreeAttemptResolver freeAttempts;

    /** Acceso de Courses, consultado antes de la transacción de progreso. */
    private final ProgressAccessReader accessReader;

    /** Excepciones del alumno, compartidas con el gate. */
    private final StudentExceptionReader exceptions;

    /**
     * Progreso completo del alumno en el roadmap. Inventario se consulta una
     * sola vez y el evaluador reutiliza ese resultado en todos los nodos.
     * @param ref roadmap que resolvió la ruta (T-17.2)
     * @param studentId alumno consultado
     * @return XP, vidas vigentes y el estado de cada nodo
     */
    public StudentProgress progressFor(RoadmapRef ref, UUID studentId) {
        return progressFor(ref, studentId, null);
    }

    /**
     * Progreso limitado a ciertas unidades (T-44.2). El XP es el del curso, o
     * el propio si la ruta nombró un roadmap en modo ROADMAP (T-17.3).
     * @param ref roadmap que resolvió la ruta (T-17.2)
     * @param studentId alumno consultado
     * @param visibleSectionIds unidades que cuentan; null = todas
     * @return XP, vidas vigentes y el estado de cada nodo visible
     */
    public StudentProgress progressFor(RoadmapRef ref, UUID studentId, Set<UUID> visibleSectionIds) {
        return progressOf(ref, studentId,
                section -> visibleSectionIds == null || visibleSectionIds.contains(section.getId()));
    }

    /**
     * Progreso que ve el propio alumno: sin las unidades ocultas (T-36.3), que
     * no recibe en el mapa y por eso tampoco deben pesar en su avance.
     * @param ref roadmap que resolvió la ruta (T-17.2)
     * @param studentId alumno consultado
     * @param groupSectionIds unidades de su comisión; null = todas
     * @return XP, vidas vigentes y el estado de cada nodo que el alumno ve
     */
    public StudentProgress progressForStudentView(RoadmapRef ref, UUID studentId, Set<UUID> groupSectionIds) {
        return progressOf(ref, studentId, section -> section.isVisibleToStudent()
                && (groupSectionIds == null || groupSectionIds.contains(section.getId())));
    }

    /** Agregado de salud sin Gate; tolera caídas de Accounting.
     * @param ref roadmap principal
     * @param studentId alumno consultado
     * @param groupSectionIds unidades de comisión
     * @param studentView filtra unidades ocultas
     * @return avance, XP y racha actual/máxima */
    public HealthSummary healthSummary(RoadmapRef ref, UUID studentId, Set<UUID> groupSectionIds,
                                      boolean studentView) {
        // Puede hacer fallback HTTP contra Courses; resuélvelo antes de abrir la
        // transacción que lee el roadmap, el progreso y el ledger local.
        StudentCourseEntity enrollment = enrollmentResolver.requireEnrolled(ref.courseCohortId(), studentId);
        return healthReader.read(ref, studentId, groupSectionIds, studentView, enrollment);
    }

    /**
     * Datos del roadmap necesarios para el endpoint compacto de salud.
     * @param completedNodes cantidad de nodos completados
     * @param totalNodes cantidad de nodos incluidos en el resumen
     * @param xpTotal XP acumulado por el alumno
     * @param recoveryPending indica si hay una recuperación de vida pendiente
     * @param streak racha del alumno
     */
    public record HealthSummary(int completedNodes, int totalNodes, long xpTotal, boolean recoveryPending,
                                StreakService.StreakView streak) {
    }

    private StudentProgress progressOf(RoadmapRef ref, UUID studentId, Predicate<SectionEntity> counts) {
        return progressOf(ref, studentId, counts, true);
    }

    private StudentProgress progressOf(RoadmapRef ref, UUID studentId, Predicate<SectionEntity> counts,
                                       boolean asksForFreeAttempts) {
        UUID courseCohortId = ref.courseCohortId();
        ref.requireRoadmapId();
        // Courses y Accounting responden por HTTP: se consultan antes de abrir
        // la transacción.
        StudentCourseEntity state = enrollmentResolver.requireEnrolled(courseCohortId, studentId);
        Function<NodeEntity, UnitAccess> access = accessReader.resolve(ref, studentId, counts);
        StudentLives lives = inventory.fetchLives(courseCohortId, studentId);
        LocalProgress local = transactions.execute(status ->
                localProgress(ref, studentId, counts, state, lives, access));
        if (!asksForFreeAttempts) {
            return local.progress();
        }
        // #438: los nodos que el resultado dejó en no_lives se le consultan al Motor
        // fuera de la transacción, con las entidades ya leídas.
        Set<UUID> blockedByLives = local.progress().nodes().stream()
                .filter(view -> view.blockReason() == NodeBlockReason.NO_LIVES)
                .map(NodeProgressView::nodeId)
                .collect(Collectors.toSet());
        if (blockedByLives.isEmpty()) {
            return local.progress();
        }
        List<NodeEntity> candidates = local.nodes().stream()
                .filter(node -> blockedByLives.contains(node.getId()))
                .toList();
        Set<UUID> free = freeAttempts.freeNodes(courseCohortId, studentId, candidates);
        return free.isEmpty() ? local.progress() : withFreeNodesEnabled(local.progress(), free);
    }

    /**
     * Progreso calculado en la transacción, con los nodos que evaluó.
     * @param progress progreso del alumno
     * @param nodes nodos evaluados, ya cargados
     */
    private record LocalProgress(StudentProgress progress, List<NodeEntity> nodes) {
    }

    // Las vidas son la última regla del gate (GateEvaluator.conclude): un nodo
    // que solo ellas bloqueaban y cuyo próximo intento no arriesga una vida
    // queda habilitado, sin volver a leer el roadmap.
    private static StudentProgress withFreeNodesEnabled(StudentProgress progress, Set<UUID> free) {
        List<NodeProgressView> nodes = progress.nodes().stream()
                .map(view -> view.blockReason() == NodeBlockReason.NO_LIVES && free.contains(view.nodeId())
                        ? new NodeProgressView(view.nodeId(), NodeStatus.ENABLED, null,
                                view.completionCountable(), view.missing(), view.unitMissing())
                        : view)
                .toList();
        return new StudentProgress(progress.studentId(), progress.courseCohortId(), progress.roadmapId(),
                progress.xpTotal(), progress.currentLives(), progress.reservedLives(), progress.freeLives(),
                progress.recoveryPending(), progress.currentStreak(), progress.maxStreak(), nodes);
    }

    private LocalProgress localProgress(RoadmapRef ref, UUID studentId, Predicate<SectionEntity> counts,
                                        StudentCourseEntity state, StudentLives lives,
                                        Function<NodeEntity, UnitAccess> access) {
        UUID courseCohortId = ref.courseCohortId();
        RoadmapEntity roadmap = roadmaps.findById(ref.requireRoadmapId()).orElseThrow(ref::notFound);
        List<NodeEntity> candidateNodes = roadmap.getSections().stream()
                .filter(counts)
                .flatMap(section -> section.getNodes().stream())
                .toList();
        List<UUID> nodeIds = candidateNodes.stream().map(NodeEntity::getId).toList();
        GateEvaluator.Context context = new GateEvaluator.Context(roadmap.isArchived(), true, () -> lives, access)
                .withStudentExceptions(exceptions.forNodes(courseCohortId, studentId, nodeIds));
        Set<UUID> completedChallengeIds = nodeIds.isEmpty()
                ? Set.of()
                : new HashSet<>(completedNodes.findNodeIdsByStudentIdAndNodeIdIn(studentId, nodeIds));
        Set<UUID> readContentIds = nodeIds.isEmpty()
                ? Set.of()
                : new HashSet<>(contentReadings.findNodeIdsByStudentIdAndNodeIdIn(studentId, nodeIds));
        Set<UUID> resultNodeIds = new HashSet<>(completedChallengeIds);
        resultNodeIds.addAll(readContentIds);
        if (!nodeIds.isEmpty()) {
            resultNodeIds.addAll(movements.findNodeIdsByStudentIdAndNodeIdIn(studentId, nodeIds));
        }
        Map<UUID, Boolean> sectionSatisfied = new HashMap<>();
        candidateNodes.stream().map(node -> node.getSection().getId()).distinct().forEach(sectionId ->
                sectionSatisfied.put(sectionId, evaluator.sectionSatisfied(sectionId, studentId)));
        GateEvaluator.ProgressFacts facts = new GateEvaluator.ProgressFacts(
                Set.copyOf(resultNodeIds), sectionSatisfied, new HashMap<>());
        List<NodeProgressView> nodeViews = candidateNodes.stream()
                .map(node -> viewOf(node, studentId, context, completedChallengeIds, readContentIds, facts,
                        state.isRecoveryPending()))
                .toList();
        long xp = xpScopes.xpOf(XpScope.of(ref, roadmap), state);
        StreakService.StreakView streak = streaks.view(studentId, courseCohortId);
        return new LocalProgress(new StudentProgress(studentId, courseCohortId, roadmap.getId(), xp,
                lives.currentLives(),
                lives.reservedLives(), lives.freeLives(), state.isRecoveryPending(),
                streak.current(), streak.max(), nodeViews), candidateNodes);
    }

    /**
     * Página de progreso de toda la cohorte, para consumidores de servicio
     * (#134). El mismo cálculo que el individual, sin comisión y sin preguntar
     * al Motor por intentos gratis (#438): sin vidas libres, queda {@code no_lives}.
     * @param ref roadmap que resolvió la ruta (T-17.2); los alumnos son los del curso
     * @param pageable página pedida (orden estable por studentId)
     * @return página de {@link StudentProgress}
     */
    public CohortProgressPage cohortProgress(RoadmapRef ref, Pageable pageable) {
        Page<StudentCourseEntity> students = studentCourses.pageActiveByCourseCohortId(ref.courseCohortId(), pageable);
        List<StudentProgress> content = students.getContent().stream()
                // Sin la consulta del #438: serían una o más llamadas al Motor por alumno.
                .map(row -> progressOf(ref, row.getStudentId(), section -> true, false))
                .toList();
        return new CohortProgressPage(content, students.getNumber(), students.getSize(),
                students.getTotalElements(), students.getTotalPages());
    }

    // Estado y motivo de un nodo, con lo que le falta si lo bloquea una regla.
    private NodeProgressView viewOf(NodeEntity node, UUID studentId, GateEvaluator.Context context,
                                    Set<UUID> completedChallengeIds, Set<UUID> readContentIds,
                                    GateEvaluator.ProgressFacts facts, boolean recoveryPending) {
        if (isCompleted(node, completedChallengeIds, readContentIds)) {
            return progressView(node, NodeStatus.COMPLETED, null, null, null, recoveryPending);
        }
        NodeBlockReason reason = blockReasonOf(node, studentId, context, facts);
        if (reason == null) {
            return progressView(node, NodeStatus.ENABLED, null, null, null, recoveryPending);
        }
        Optional<RuleGap> gap = evaluator.missingOf(node, studentId, reason, facts);
        // Solo las reglas de unidad exigen secciones: ahí se nombran las zonas.
        return reason == NodeBlockReason.UNIT_PREREQUISITE_PENDING
                ? progressView(node, NodeStatus.LOCKED, reason, null,
                        MissingRule.from(gap.orElse(null), ruleReads::parentOf), recoveryPending)
                : progressView(node, NodeStatus.LOCKED, reason, MissingRule.from(gap.orElse(null)),
                        null, recoveryPending);
    }

    private static NodeProgressView progressView(NodeEntity node, NodeStatus status, NodeBlockReason reason,
                                                 MissingRule missing, MissingRule unitMissing, boolean recoveryPending) {
        boolean countable = CompletionCountability.isCountable(node, recoveryPending);
        return new NodeProgressView(node.getId(), status, reason, countable, missing, unitMissing);
    }

    /**
     * Indica si el nodo se encuentra completado o leído.
     * @param node nodo consultado
     * @param completedChallengeIds identificadores de desafíos superados
     * @param readContentIds identificadores de contenidos leídos
     * @return true si ya está superado o leído
     */
    private boolean isCompleted(NodeEntity node, Set<UUID> completedChallengeIds, Set<UUID> readContentIds) {
        if (node.getType() == NodeType.CONTENT) {
            return readContentIds.contains(node.getId());
        }
        return completedChallengeIds.contains(node.getId());
    }

    private NodeBlockReason blockReasonOf(NodeEntity node, UUID studentId, GateEvaluator.Context context,
                                          GateEvaluator.ProgressFacts facts) {
        // El inicio y el fin marcan los bordes de la unidad: nunca se
        // bloquean (HU-64, T-64.1).
        if (node.getType().isBoundary()) {
            return null;
        }
        if (node.isChallengeUnavailable()) {
            return NodeBlockReason.CHALLENGE_UNAVAILABLE;
        }
        if (!node.isAvailable()) {
            return NodeBlockReason.NODE_UNAVAILABLE;
        }
        if (!node.isChallengePublished()) {
            return NodeBlockReason.CHALLENGE_NOT_PUBLISHED;
        }
        GateEvaluation decision = node.getType() == NodeType.CONTENT
                ? evaluator.evaluateForReadingProgress(node, studentId, context, facts)
                : evaluator.evaluateForProgress(node, studentId, context, facts);
        return decision.eligible() ? null : NodeBlockReason.from(decision.reason());
    }
}
