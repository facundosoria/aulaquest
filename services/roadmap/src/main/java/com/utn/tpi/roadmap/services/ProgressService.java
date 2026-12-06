package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.ProgressDtos.ChallengeResult;
import com.utn.tpi.roadmap.dtos.ProgressDtos.ContentRead;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.ContentReadingEntity;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.events.ChallengeResultRectifiedPayload;
import com.utn.tpi.roadmap.events.DuplicateEventException;
import com.utn.tpi.roadmap.events.NodeCompletedPayload;
import com.utn.tpi.roadmap.events.NodeUnlockedPayload;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import com.utn.tpi.roadmap.events.XpEventLimits;
import com.utn.tpi.roadmap.events.outbox.OutboxService;
import com.utn.tpi.roadmap.models.AvailabilityWindow;
import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.models.Node;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.Roadmap;
import com.utn.tpi.roadmap.models.Section;
import com.utn.tpi.roadmap.models.StudentCourse;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.services.groups.GroupAccessService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Nuestra parte del flujo de un desafío (§3.0): habilitar el inicio
 * y registrar el resultado.
 * Roadmap no calcula XP ni maneja el ciclo de vida del intento.
 */
@Service
@Slf4j
@RequiredArgsConstructor
@SuppressWarnings("PMD.GodClass")
public class ProgressService {

    /** Clave de {@code messages.properties} para un nodo que no existe. */
    private static final String NODE_NOT_FOUND = "node.not-found";

    /** Unique de {@code event_id} (ALTA-2). */
    private static final String UNIQUE_EVENT_ID_CONSTRAINT = "uq_xp_movement_event_id";

    /** Clave de log para eventos duplicados. */
    private static final String EVENT_DUPLICATE = "event.duplicate";

    /** Estado de un intento aprobado en el ledger. */
    private static final String STATUS_APPROVED = "APPROVED";

    /** Repositorio de roadmaps. */
    private final RoadmapRepository roadmaps;

    /** Estado de estudiantes por curso. */
    private final StudentCourseRepository studentCourses;

    /** Matrícula activa con fallback pull contra Courses (HU-48, T9). */
    private final EnrollmentResolver enrollmentResolver;

    /** Movimientos de XP. */
    private final XpMovementRepository movements;

    /** Nodos superados. */
    private final CompletedNodeRepository completedNodes;

    /** Aprobado del desafío en otros nodos del roadmap (#471). */
    private final ChallengeApprovals challengeApprovals;

    /** Reglas de prerrequisitos AND/OR (D-01, RF-CUR-06 reescrito). */
    private final PrerequisiteService prerequisites;

    /** Reglas de desbloqueo del nodo: las mismas que decide el gate. */
    private final GateEvaluator gateEvaluator;

    /** Unit prerequisite evaluator, used to persist the completion entry cause. */
    private final SectionPrerequisiteService sectionPrerequisites;

    /** Nodos vigentes. */
    private final NodeRepository nodes;

    /** Lecturas de contenido registradas. */
    private final ContentReadingRepository contentReadings;

    /** Textos de error para excepciones que no viajan por HTTP (RF-NFR-07). */
    private final MessageSource messages;

    /** Servicio de outbox transaccional para emisión de eventos (T-01.12.5). */
    private final OutboxService outbox;

    /** Otorga las insignias que el resultado deja cumplidas (T-21.1). */
    private final BadgeEvaluator badgeEvaluator;

    /** Registra los días con actividad para la racha (HU-73, T-73.1). */
    private final ActivityDayService activityDays;

    /** Resuelve el nodo del resultado (D-EVCIERRE-02). */
    private final ChallengeNodeResolver nodeResolver;

    /** Roadmap del resultado del Motor (T-19.4). */
    private final ResultRoadmapLocator roadmapLocator;

    /** Acceso por comisión a la unidad del nodo (HU-44, T-44.3). */
    private final GroupAccessService groupAccess;

    /** Disponibilidad de desafíos para Tema 11 (#252). */
    private final MandatoryAvailabilityEvents mandatoryAvailability;

    /** Transacciones cortas alrededor de la lectura de la matrícula. */
    private final TransactionTemplate transactions;

    /**
     * Guarda el resultado del motor en una transacción (ledger y
     * {@code total_xp} alineados), con la fila del alumno bloqueada (H3) e
     * idempotente por {@code eventId}. Nodo ya superado (#270): movimiento
     * con XP 0, sin completado ni desbloqueos.
     * @param eventId eventId del envelope
     * @param result resultado del motor
     */
    @Transactional
    public void recordResult(UUID eventId, ChallengeResult result) {
        recordResult(eventId, result, 0L);
    }

    /**
     * Igual que {@link #recordResult(UUID, ChallengeResult)}, con el XP de bono que
     * el Motor informó dentro del total (#518). Es un desglose: no cambia el XP.
     * @param eventId eventId del envelope
     * @param result resultado del motor
     * @param bonusXp parte de {@code result.xp()} que es bono; 0 si no se informó
     */
    @Transactional
    public void recordResult(UUID eventId, ChallengeResult result, long bonusXp) {
        requireValidXp(eventId, result.xp());
        AttemptResultEvidence.requireConsistentVerdict(result.attemptId(), result.passed(), result.requiredMinimumsMet(), messages);
        if (movements.existsByEventId(eventId)) {
            movements.findByEventId(eventId).ifPresent(stored -> AttemptResultEvidence.verifyClosure(stored, result, messages));
            log.debug(message(EVENT_DUPLICATE, eventId));
            mandatoryAvailability.request(result.courseCohortId(), result.studentId());
            return;
        }
        StudentCourseEntity entity = studentCourses
                .findWithLockByCourseCohortIdAndStudentId(result.courseCohortId(), result.studentId())
                .orElseThrow(() -> new NonRetryableEventException(
                        message("student.not-enrolled", result.courseCohortId())));
        if (movements.existsByEventId(eventId)) {
            movements.findByEventId(eventId).ifPresent(stored -> AttemptResultEvidence.verifyClosure(stored, result, messages));
            log.debug(message(EVENT_DUPLICATE, eventId));
            mandatoryAvailability.request(result.courseCohortId(), result.studentId());
            return;
        }
        if (isRepeatedClosure(result)) {
            return;
        }
        Roadmap roadmap = roadmapLocator.locate(result);

        // D-EVCIERRE-02: nodeId primario, challengeId como fallback legacy.
        Node node = nodeResolver.resolve(roadmap, result);
        Section section = roadmap.sectionContaining(n -> n.getId().equals(node.getId())).orElseThrow();
        boolean passedHere = completedNodes.existsByStudentIdAndNodeId(result.studentId(), node.getId());
        // #471: el desafío aprobado en un nodo borrado del roadmap no se vuelve a pagar.
        boolean passedElsewhere = !passedHere && result.challengeId() != null
                && challengeApprovals.isApprovedElsewhere(result.studentId(), roadmap.getId(),
                        result.challengeId(), node.getId());
        boolean alreadyPassed = passedHere || passedElsewhere;
        insertMovement(eventId, result, node.getId(), section.getId(), roadmap, alreadyPassed, bonusXp);
        if (passedElsewhere) {
            challengeApprovals.complete(result.courseCohortId(), node.getId(), List.of(result.studentId()));
        }
        if (alreadyPassed) {
            return;
        }

        // T-17.3: un roadmap en modo ROADMAP no suma al curso; su XP sale del ledger.
        if (roadmap.addsToCourseXp()) {
            StudentCourse state = entity.toModel();
            // Las vidas y vidas perdidas quedan intactas: D-HU3-01
            // (la tarea de ranking decide la fuente).
            state.addXp(result.xp());
            entity.updateFrom(state);
        }

        if (result.passed()) {
            completeNode(result, node.getId(), section.getId(), eventId);
        }
        // T-20.2: el XP suma aunque el intento no apruebe: puede abrir nodos.
        if (result.xp() > 0) {
            XpScope xpScope = roadmap.addsToCourseXp()
                    ? XpScope.ofCourse(result.courseCohortId())
                    : new XpScope(result.courseCohortId(), roadmap.getId());
            publishUnlocked(result, prerequisites.recordXpUnlocks(xpScope, result.studentId(), eventId));
        }
        // Va después del XP y del completado: los criterios ya ven este resultado.
        // Insignias por curso (DEC-006): usan total_xp, sin el XP de roadmaps ROADMAP.
        awardBadges(result, entity.getTotalXp());

        // Disponibilidad de desafíos para Tema 11 (#252): se recalcula después
        // del commit, nunca dentro de la transacción del XP.
        mandatoryAvailability.request(result.courseCohortId(), result.studentId());
    }

    /**
     * Insignias del cierre: el tutorial solo da la suya.
     * @param result resultado del Motor
     * @param totalXp XP del alumno
     */
    private void awardBadges(ChallengeResult result, long totalXp) {
        if (!result.ideTutorial()) {
            badgeEvaluator.awardEarned(result.courseCohortId(), result.studentId(), totalXp,
                    result.attemptNumber(), result.passed());
        } else if (result.passed()) {
            badgeEvaluator.awardIdeTutorial(result.courseCohortId(), result.studentId());
        }
    }

    private boolean isRepeatedClosure(ChallengeResult result) {
        if (result.attemptId() == null) {
            return false;
        }
        List<XpMovementEntity> attempt = movements.findByAttemptIdOrderByResultRevisionAsc(result.attemptId());
        if (attempt.isEmpty()) {
            return false;
        }
        AttemptResultEvidence.verifyClosure(attempt.getFirst(), result, messages);
        return true;
    }

    private void completeNode(ChallengeResult result, UUID nodeId, UUID sectionId, UUID eventId) {
        boolean crossUnitException = !sectionPrerequisites.isSatisfied(sectionId, result.studentId())
                && prerequisites.soleCrossUnitNodeLeaf(nodeId)
                        .filter(leaf -> prerequisites.isNodeSatisfied(leaf, result.studentId()))
                        .isPresent();
        // Un nodo reabierto conserva su fila (única por alumno y nodo): se revive
        // en vez de insertar otra, que rompería el unique.
        if (completedNodes.restoreDeleted(result.studentId(), nodeId, crossUnitException) == 0) {
            completedNodes.save(CompletedNodeEntity.builder().studentId(result.studentId()).nodeId(nodeId)
                    .enteredViaCrossUnitException(crossUnitException).build());
        }
        // HU-73: la actividad se escribe en esta misma transacción para que la
        // racha y la insignia del día del resultado se evalúen juntas y para
        // que un rollback no deje actividad huérfana.
        activityDays.registerInCurrentTransaction(result.studentId(), result.courseCohortId(), Instant.now());
        outbox.enqueue(OutboxService.NODE_COMPLETED, OutboxService.AGGREGATE_NODE, nodeId,
                result.courseCohortId(), result.studentId(), new NodeCompletedPayload(result.courseCohortId(),
                        result.studentId(), nodeId, result.challengeId(), sectionId));
        publishUnlocked(result, prerequisites.recordUnlocksAfter(nodeId, result.studentId(), eventId));
    }

    /** Aplica una revisión compensatoria del resultado sin alterar el ledger histórico.
     * @param eventId id del evento
     * @param payload resultado rectificado
     */
    @Transactional
    public void applyRectification(UUID eventId, ChallengeResultRectifiedPayload payload) {
        requireValidXp(eventId, payload.targetExperience());
        StudentCourseEntity enrollment = studentCourses.findWithLockByCourseCohortIdAndStudentId(
                payload.courseId(), payload.userId()).orElse(null);
        if (enrollment == null) {
            throw new NonRetryableEventException(message("event.rectification-not-enrolled", eventId, payload.userId()));
        }
        // Antes de validar la revisión: la reversión ocupa un número que Motor no
        // conoce, y una rectificación con ese número no debe llegar a la DLT.
        if (movements.findByAttemptIdOrderByResultRevisionAsc(payload.attemptId()).stream()
                .anyMatch(XpMovementEntity::isReversal)) {
            log.info(message("event.reversal-ignored", eventId, payload.attemptId()));
            return;
        }
        List<XpMovementEntity> attempt = validRectificationAttempt(eventId, payload);
        if (attempt.isEmpty()) {
            return;
        }
        XpMovementEntity closure = attempt.getFirst();
        Boolean minimums = AttemptResultEvidence.minimums(attempt, payload.requiredMinimumsMet(), messages);
        Integer maxScore = AttemptResultEvidence.scale(attempt, payload.maxScore(), messages);
        AttemptResultEvidence.verifyScore(payload.attemptId(), payload.score(), maxScore, messages);
        AttemptResultEvidence.requireConsistentVerdict(payload.attemptId(), STATUS_APPROVED.equals(payload.status()),
                minimums, payload.waivesMinimums(), messages);
        long priorXp = attempt.stream().mapToLong(XpMovementEntity::getXp).sum();
        boolean approved = STATUS_APPROVED.equals(payload.status());
        boolean nodeCompleted = completedNodes.existsByStudentIdAndNodeId(payload.userId(), closure.getNodeId());
        // Un examen se rinde una sola vez y un nodo inexistente no se reabre:
        // ninguna revisión los habilita para reintentar.
        boolean cannotReopen = nodes.findById(closure.getNodeId())
                .map(node -> node.getType() == NodeType.EXAM).orElse(true);
        boolean frozen = attempt.stream().anyMatch(XpMovementEntity::isPostPassRepeat);
        // El intento quedó pending_redo: otra revisión del mismo intento no lo completa
        // ni paga el target; el rehacer llega como intento nuevo.
        boolean pendingRedo = hasPendingRedo(attempt);
        // Suba de target: el intento deja de pagar y el nodo se reabre para rehacer.
        // Solo aplica al intento que sostiene la fila: un reintento D4 no reabre.
        Long previousTarget = targetOf(attempt);
        boolean targetRaised = !frozen && !cannotReopen && approved && nodeCompleted && lastStatusApproved(attempt)
                && previousTarget != null && payload.targetExperience() > previousTarget;
        // D4: la fila sigue vigente (la sostiene este intento u otro) y esta
        // revisión no es la aprobación que la creó: no vuelve a pagar el objetivo.
        // Si la baja anterior reabrió el nodo (`nodeCompleted` falso), esta
        // aprobación es la que lo recupera.
        boolean d4Repeat = !frozen && !targetRaised && approved && nodeCompleted
                && !lastStatusApproved(attempt);
        // Aprobado sin la fila vigente: la completa o la revive. No se ata a la
        // historia del intento ni a `frozen`: el D4 es del XP, no del completado.
        boolean newlyCompleted = isNewlyCompleted(approved, nodeCompleted, pendingRedo);
        boolean reopened = !cannotReopen && !approved && nodeCompleted && lastStatusApproved(attempt)
                && !otherAttemptApproved(closure, payload.attemptId());
        long expectedXp = rectifiedXp(approved, frozen, d4Repeat, targetRaised, pendingRedo,
                payload.targetExperience());
        boolean postPassRepeat = frozen || d4Repeat;
        long delta = expectedXp - priorXp;
        // El bono es parte del XP: si la rectificación baja el XP por debajo, baja con él.
        long priorBonus = attempt.stream().mapToLong(XpMovementEntity::getBonusXp).sum();
        long bonusDelta = Math.min(priorBonus, Math.max(0L, expectedXp)) - priorBonus;
        movements.saveAndFlush(XpMovementEntity.builder().eventId(eventId)
                    .courseCohortId(closure.getCourseCohortId()).studentId(closure.getStudentId())
                    .challengeId(closure.getChallengeId()).sectionId(closure.getSectionId())
                    .roadmapId(closure.getRoadmapId()).countedInCourse(closure.isCountedInCourse())
                    .xp(delta).bonusXp(bonusDelta).score(payload.score()).postPassRepeat(postPassRepeat)
                    .pendingRedo(targetRaised || pendingRedo)
                    .ideTutorial(closure.isIdeTutorial())
                    .requiredMinimumsMet(minimums).minimumsWaived(payload.minimumsWaived())
                    .maxScore(maxScore).targetExperience(payload.targetExperience())
                    .previousResultRevision(payload.previousResultRevision()).sourceRevision(payload.sourceRevision())
                    .attemptId(closure.getAttemptId()).resultRevision(payload.resultRevision())
                    .status(payload.status()).nodeId(closure.getNodeId()).attemptNumber(closure.getAttemptNumber())
                    .build());
        if (closure.isCountedInCourse()) {
            StudentCourse state = enrollment.toModel();
            state.addXp(delta);
            enrollment.updateFrom(state);
        }
        ChallengeResult result = new ChallengeResult(closure.getCourseCohortId(), closure.getStudentId(),
                closure.getChallengeId(), delta, false, approved, closure.getNodeId(), payload.score(),
                closure.getAttemptNumber(), closure.getAttemptId(), payload.status(), null, null,
                closure.isIdeTutorial());
        if (reopened || targetRaised) {
            reopenNode(closure);
        }
        finishRectification(eventId, closure, enrollment, result, newlyCompleted, delta);
    }

    /** Un intento aprobado bajó a no aprobado y ningún otro lo aprueba:
     * el nodo deja de estar superado. La fila se da de baja lógica y las reglas
     * de prerrequisitos la ven como no completada, así los dependientes vuelven
     * a bloquearse. XP, desbloqueos registrados e insignias no se tocan.
     * @param closure cierre del intento rectificado
     */
    private void reopenNode(XpMovementEntity closure) {
        completedNodes.findByStudentIdAndNodeId(closure.getStudentId(), closure.getNodeId()).ifPresent(row -> {
            row.softDelete();
            completedNodes.save(row);
        });
    }

    private boolean lastStatusApproved(List<XpMovementEntity> attempt) {
        XpMovementEntity last = attempt.getLast();
        return STATUS_APPROVED.equals(last.getStatus()) && !last.isPendingRedo();
    }

    private static boolean hasPendingRedo(List<XpMovementEntity> attempt) {
        return attempt.stream().anyMatch(XpMovementEntity::isPendingRedo);
    }

    private static boolean isNewlyCompleted(boolean approved, boolean nodeCompleted, boolean pendingRedo) {
        return approved && !nodeCompleted && !pendingRedo;
    }

    private static long rectifiedXp(boolean approved, boolean frozen, boolean d4Repeat,
            boolean targetRaised, boolean pendingRedo, long targetExperience) {
        if (frozen || d4Repeat || targetRaised || pendingRedo) {
            return 0L;
        }
        return approved ? targetExperience : 0L;
    }

    /** Target vigente del intento: el de la última revisión que lo informó.
     * @param attempt movimientos del intento, en orden de revisión
     * @return el target, o null si ninguna revisión lo informó
     */
    private static Long targetOf(List<XpMovementEntity> attempt) {
        for (int index = attempt.size() - 1; index >= 0; index--) {
            Long target = attempt.get(index).getTargetExperience();
            if (target != null) {
                return target;
            }
        }
        return null;
    }

    /** Indica si otro intento del alumno en el nodo sigue aprobado en su última
     * revisión.
     * @param closure cierre del intento rectificado
     * @param attemptId intento que se rectifica
     * @return true si el nodo sigue superado por otro intento
     */
    private boolean otherAttemptApproved(XpMovementEntity closure, UUID attemptId) {
        Map<UUID, XpMovementEntity> latest = new HashMap<>();
        boolean approvedWithoutAttempt = false;
        for (XpMovementEntity movement : movements.findByStudentIdAndNodeId(closure.getStudentId(),
                closure.getNodeId())) {
            if (attemptId.equals(movement.getAttemptId())) {
                continue;
            }
            if (movement.getAttemptId() == null) {
                approvedWithoutAttempt |= STATUS_APPROVED.equals(movement.getStatus()) && !movement.isPendingRedo();
            } else {
                latest.merge(movement.getAttemptId(), movement, (a, b) ->
                        revisionOf(b) >= revisionOf(a) ? b : a);
            }
        }
        return approvedWithoutAttempt || latest.values().stream()
                .anyMatch(m -> STATUS_APPROVED.equals(m.getStatus()) && !m.isPendingRedo());
    }

    private static int revisionOf(XpMovementEntity movement) {
        return movement.getResultRevision() == null ? 0 : movement.getResultRevision();
    }

    private void finishRectification(UUID eventId, XpMovementEntity closure, StudentCourseEntity enrollment,
                                     ChallengeResult result, boolean newlyCompleted, long delta) {
        if (newlyCompleted) {
            completeNode(result, closure.getNodeId(), closure.getSectionId(), eventId);
        }
        if (delta > 0) {
            XpScope scope = closure.isCountedInCourse() ? XpScope.ofCourse(closure.getCourseCohortId())
                    : new XpScope(closure.getCourseCohortId(), closure.getRoadmapId());
            publishUnlocked(result, prerequisites.recordXpUnlocks(scope, closure.getStudentId(), eventId));
        }
        if (delta > 0 || newlyCompleted) {
            awardBadges(result, enrollment.getTotalXp());
        }
        mandatoryAvailability.request(closure.getCourseCohortId(), closure.getStudentId());
        log.info(message("event.rectification-applied", eventId, delta));
    }

    /** Valida que el ledger tenga cierre y que la revisión sea nueva.
     * @param eventId evento actual
     * @param payload datos rectificados
     * @return movimientos ordenados o lista vacía si corresponde ignorar
     */
    private List<XpMovementEntity> validRectificationAttempt(UUID eventId,
                                                             ChallengeResultRectifiedPayload payload) {
        List<XpMovementEntity> attempt = movements.findByAttemptIdOrderByResultRevisionAsc(payload.attemptId());
        if (attempt.isEmpty()) {
            throw new NonRetryableEventException(message("event.rectification-no-closure", eventId, payload.attemptId()));
        }
        XpMovementEntity closure = attempt.stream().filter(m -> Integer.valueOf(1).equals(m.getResultRevision()))
                .findFirst().orElse(null);
        if (closure == null) {
            throw new NonRetryableEventException(message("event.rectification-no-closure", eventId, payload.attemptId()));
        }
        AttemptResultEvidence.verifyIdentity(closure, payload, messages);
        movements.findByEventId(eventId).ifPresent(stored -> {
            if (!payload.attemptId().equals(stored.getAttemptId())) {
                throw new NonRetryableEventException(message("event.result-conflict.event-identity", eventId));
            }
            AttemptResultEvidence.verifyRevision(stored, payload, messages);
        });
        attempt.stream().filter(m -> payload.resultRevision().equals(m.getResultRevision())).findFirst()
                .ifPresent(stored -> AttemptResultEvidence.verifyRevision(stored, payload, messages));
        XpMovementEntity last = attempt.getLast();
        if (payload.resultRevision() <= last.getResultRevision()) {
            log.info(message("event.rectification-old-revision", eventId, payload.resultRevision()));
            return List.of();
        }
        AttemptResultEvidence.verifyPreviousRevision(last, payload, messages);
        return attempt;
    }

    private void publishUnlocked(ChallengeResult result, List<UUID> unlocked) {
        publishUnlocked(result.courseCohortId(), result.studentId(), unlocked);
    }

    private void publishUnlocked(UUID courseCohortId, UUID studentId, List<UUID> unlocked) {
        unlocked.forEach(nodeId -> outbox.enqueue(OutboxService.NODE_UNLOCKED, OutboxService.AGGREGATE_NODE,
                nodeId, courseCohortId, studentId,
                new NodeUnlockedPayload(courseCohortId, studentId, nodeId)));
    }

    // Registra el movimiento del cierre. El roadmap guarda su id y si suma al
    // curso (T-17.3). postPassRepeat: el nodo ya estaba aprobado, XP 0.
    // bonusXp: bono del Motor (#518), acotado al XP que se guarda.
    private void insertMovement(UUID eventId, ChallengeResult result, UUID nodeId, UUID sectionId, Roadmap roadmap,
                                boolean postPassRepeat, long bonusXp) {
        long storedXp = postPassRepeat ? 0 : result.xp();
        try {
            movements.saveAndFlush(XpMovementEntity.builder()
                    .eventId(eventId)
                    .courseCohortId(result.courseCohortId())
                    .studentId(result.studentId())
                    .challengeId(result.challengeId())
                    .sectionId(sectionId)
                    .roadmapId(roadmap.getId())
                    .countedInCourse(roadmap.addsToCourseXp())
                    .xp(storedXp)
                    .bonusXp(Math.max(0L, Math.min(bonusXp, storedXp)))
                    .score(result.score())
                    .maxScore(result.maxScore()).requiredMinimumsMet(result.requiredMinimumsMet())
                    .targetExperience(result.xp())
                    .postPassRepeat(postPassRepeat)
                    .ideTutorial(result.ideTutorial())
                    .attemptId(result.attemptId())
                    .resultRevision(result.attemptId() == null ? null : 1)
                    .status(result.status())
                    .nodeId(nodeId)
                    .attemptNumber(result.attemptNumber())
                    .build());
        } catch (DataIntegrityViolationException ex) {
            // En cierres institucionales, una carrera se relee tras rollback en el reintento.
            // No se confirma una colisión de identidad sin verificar su evidencia.
            if (result.attemptId() == null && isEventIdConstraintViolation(ex)) {
                throw new DuplicateEventException(message(EVENT_DUPLICATE, eventId), ex);
            }
            throw ex;
        }
    }

    /**
     * Revisa si es el unique de event_id (ALTA-2).
     * @param ex violación de integridad
     * @return true si coincide el constraint
     */
    private boolean isEventIdConstraintViolation(DataIntegrityViolationException ex) {
        org.hibernate.exception.ConstraintViolationException cve = findConstraintViolationException(ex);
        if (cve == null || cve.getConstraintName() == null || cve.getConstraintName().isBlank()) {
            return false;
        }
        String raw = cve.getConstraintName().trim().replace("\"", "");
        String token = raw.split("\\s+")[0];
        int dotIndex = token.lastIndexOf('.');
        String name = dotIndex >= 0 ? token.substring(dotIndex + 1) : token;
        return UNIQUE_EVENT_ID_CONSTRAINT.equalsIgnoreCase(name);
    }

    /**
     * Busca la excepción de Hibernate en la causa.
     * @param ex excepción a inspeccionar
     * @return la excepción encontrada o null
     */
    private org.hibernate.exception.ConstraintViolationException findConstraintViolationException(Throwable ex) {
        Throwable current = ex;
        while (current != null) {
            if (current instanceof org.hibernate.exception.ConstraintViolationException cve) {
                return cve;
            }
            current = current.getCause();
        }
        return null;
    }

    /**
     * Rechaza un XP fuera del rango aceptado antes de tocar el ledger o
     * {@code total_xp}. El evento se clasifica como no reintentable y va a la DLT.
     * @param eventId evento de origen
     * @param xp XP recibido o XP objetivo de una rectificación
     */
    private void requireValidXp(UUID eventId, Long xp) {
        if (!XpEventLimits.isValid(xp)) {
            throw new NonRetryableEventException(
                    message("event.xp-out-of-range", eventId, xp, XpEventLimits.MAX_XP_PER_EVENT));
        }
    }

    /**
     * Resuelve un mensaje para excepciones que no viajan por HTTP, como
     * {@link NonRetryableEventException} (RF-NFR-07).
     * @param code clave sin el prefijo {@code error.}
     * @param args argumentos del mensaje
     * @return el texto resuelto
     */
    private String message(String code, Object... args) {
        return messages.getMessage("error." + code, args, Locale.getDefault());
    }

    /**
     * HU-06: el estudiante marca un nodo de contenido como leído.
     * Valida nodo disponible, tipo CONTENT, curso no archivado, inscripción activa y
     * sección desbloqueada. Idempotente por (estudiante, nodo): CA2.
     * @param nodeId nodo de contenido
     * @param studentId estudiante autenticado por el Gateway
     * @return la lectura, con la fecha de la primera vez que se marcó
     */
    public ContentRead markAsRead(UUID nodeId, UUID studentId) {
        ReadTarget target = transactions.execute(status -> ReadTarget.of(requireReadable(nodeId)));
        // Matrícula y restricciones responden por HTTP: se consultan sin transacción,
        // así la espera no retiene una conexión ni la fila bloqueada de la matrícula.
        enrollmentResolver.requireEnrolled(target.courseCohortId(), studentId);
        if (!target.visible()) {
            throw new ApiException(HttpStatus.NOT_FOUND, NODE_NOT_FOUND, nodeId);
        }
        groupAccess.requireAccessIncludingDates(target.courseCohortId(), studentId,
                target.courseSectionId(), null, nodeId);
        return transactions.execute(status -> recordContentRead(nodeId, studentId));
    }

    private NodeEntity requireReadable(UUID nodeId) {
        NodeEntity node = nodes.findById(nodeId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, NODE_NOT_FOUND, nodeId));
        if (node.getType() != NodeType.CONTENT) {
            throw new ApiException(HttpStatus.CONFLICT, "node.not-content", nodeId);
        }
        RoadmapEntity roadmapEntity = node.getSection().getRoadmap();
        if (roadmapEntity.isArchived()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "course.archived", roadmapEntity.getCourseCohortId());
        }
        return node;
    }

    private ContentRead recordContentRead(UUID nodeId, UUID studentId) {
        NodeEntity node = requireReadable(nodeId);
        RoadmapEntity roadmapEntity = node.getSection().getRoadmap();
        studentCourses.findWithLockByCourseCohortIdAndStudentId(roadmapEntity.getCourseCohortId(), studentId)
                .orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, "student.not-enrolled",
                        roadmapEntity.getCourseCohortId()));
        if (!node.getSection().isVisibleToStudent()) {
            throw new ApiException(HttpStatus.NOT_FOUND, NODE_NOT_FOUND, nodeId);
        }
        if (!node.isAvailable()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "node.unavailable", nodeId);
        }
        Predicate<Node> isTheNode = n -> n.getId().equals(nodeId);
        Roadmap roadmap = roadmapEntity.toModel();
        roadmap.sectionContaining(isTheNode)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, NODE_NOT_FOUND, nodeId));
        AvailabilityWindow window = AvailabilityWindow.of(node.getSection().getAvailableFrom(),
                node.getSection().getAvailableUntil(), node.getAvailableFrom(), node.getAvailableUntil());
        if (!window.isOpenAt(Instant.now())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "date.restricted", nodeId);
        }
        requireUnlocked(node, studentId);
        ReadingResult reading = recordReading(nodeId, studentId);
        List<UUID> awarded = List.of();
        if (reading.created()) {
            awarded = onContentCompleted(node, roadmapEntity, studentId);
        }
        if (node.isMandatory()) {
            // HU-73: leer o releer un obligatorio cuenta para la racha. El día se registra
            // al confirmar la lectura y fuera de su transacción: es cosmético y una carrera
            // con otra escritura del mismo día no debe revertir la lectura ni sus insignias.
            activityDays.registerAfterCommit(studentId, roadmapEntity.getCourseCohortId());
        }
        mandatoryAvailability.request(roadmapEntity.getCourseCohortId(), studentId);
        return new ContentRead(studentId, nodeId, reading.readAt(), awarded);
    }

    private List<UUID> onContentCompleted(NodeEntity node, RoadmapEntity roadmap, UUID studentId) {
        UUID courseCohortId = roadmap.getCourseCohortId();
        UUID nodeId = node.getId();
        UUID sectionId = node.getSection().getId();
        UUID completionId = UUID.randomUUID();
        outbox.enqueue(OutboxService.NODE_COMPLETED, OutboxService.AGGREGATE_NODE, nodeId,
                courseCohortId, studentId,
                new NodeCompletedPayload(courseCohortId, studentId, nodeId, null, sectionId));
        publishUnlocked(courseCohortId, studentId,
                prerequisites.recordUnlocksAfter(nodeId, studentId, completionId));
        return badgeEvaluator.awardForCompletedNode(courseCohortId, studentId, nodeId);
    }

    /**
     * Idempotencia (CA2): si ya estaba leído devuelve la fecha original;
     * si no, intenta insertar y, ante una carrera con el unique constraint,
     * relee lo que haya guardado la otra petición.
     * @param nodeId nodo de contenido
     * @param studentId estudiante
     * @return fecha original y si esta llamada creó la lectura
     */
    private ReadingResult recordReading(UUID nodeId, UUID studentId) {
        return contentReadings.findByStudentIdAndNodeId(studentId, nodeId)
                .map(reading -> new ReadingResult(reading.getReadAt(), false))
                .orElseGet(() -> new ReadingResult(contentReadings.saveAndFlush(
                        ContentReadingEntity.builder()
                                .studentId(studentId)
                                .nodeId(nodeId)
                                .build()).getReadAt(), true));
    }

    private record ReadingResult(Instant readAt, boolean created) {
    }

    /**
     * Lo que hace falta para consultar a Courses sin tener la entidad cargada.
     * @param courseCohortId cohorte del roadmap del nodo
     * @param courseSectionId sección de Courses de la unidad, o null
     * @param visible si el alumno recibe la unidad
     */
    private record ReadTarget(UUID courseCohortId, UUID courseSectionId, boolean visible) {

        private static ReadTarget of(NodeEntity node) {
            return new ReadTarget(node.getSection().getRoadmap().getCourseCohortId(),
                    node.getSection().getCourseSectionId(), node.getSection().isVisibleToStudent());
        }
    }

    /**
     * Rechaza con 403 si el evaluador del gate dice que el nodo sigue
     * bloqueado: primero la unidad requisito y después el prerrequisito.
     * @param node nodo a marcar
     * @param studentId estudiante
     */
    private void requireUnlocked(NodeEntity node, UUID studentId) {
        GateReason block = gateEvaluator.unlockBlock(node, studentId).orElse(null);
        if (block == GateReason.UNIT_PREREQUISITE_PENDING) {
            throw new ApiException(HttpStatus.FORBIDDEN, "section.prerequisite-pending",
                    node.getSection().getId());
        }
        if (block != null) {
            throw new ApiException(HttpStatus.FORBIDDEN, "node.prerequisite-pending", node.getId());
        }
    }
}
