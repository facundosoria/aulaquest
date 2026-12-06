package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.CourseAiPolicyClient;
import com.utn.tpi.roadmap.clients.courses.CourseAiPolicyUnavailableException;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.ChallengeParameters;
import com.utn.tpi.roadmap.dtos.GateDtos.AttemptType;
import com.utn.tpi.roadmap.dtos.GateDtos.ChallengeType;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import com.utn.tpi.roadmap.dtos.GateDtos.StudentException;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.StudentNodeExceptionEntity;
import com.utn.tpi.roadmap.models.AiPolicy;
import com.utn.tpi.roadmap.models.AiRoles;
import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.StudentNodeExceptionRepository;
import com.utn.tpi.roadmap.services.groups.GroupAccessService;
import com.utn.tpi.roadmap.services.groups.UnitAccess;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Evaluador del gate de HU-15; las reglas viven en {@link GateEvaluator} y
 * aquí se arma el contexto, con el control por comisión (T-44.3). Un examen
 * se rinde siempre, sin vidas (v1.13). Un origen caído es origin_unavailable
 * (T-31.1) o challenge_unavailable (T-32.1). Solo las lecturas locales abren
 * transacción: un origen lento no retiene conexión.
 */
@Slf4j
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
@Service
@RequiredArgsConstructor
public class GateService {

    /** Nodos vigentes. */
    private final NodeRepository nodes;

    /** Reglas del gate, compartidas con el progreso general (HU-14). */
    private final GateEvaluator evaluator;

    /** Puerto de vidas implementado por T-03.2; el Gate no conoce HTTP. */
    private final InventoryClient inventory;

    /** Acceso por comisión a la unidad del nodo (HU-44, T-44.3). */
    private final GroupAccessService groupAccess;

    /** Matrícula activa con fallback pull contra Courses (HU-48, T9). */
    private final EnrollmentResolver enrollmentResolver;

    /** Parámetros efectivos del nodo que viajan al Motor (override del nodo > default). */
    private final ChallengeParameterResolver parameterResolver;

    /**
     * Parámetros efectivos de la cohorte; aporta el tope PAR-13 al resolver
     * los del nodo.
     */
    private final EffectiveCourseParameterService courseParameters;

    /** Política de IA de la cohorte en Courses (#332); fuente autoritativa del permiso. */
    private final CourseAiPolicyClient courseAiPolicy;

    /** Abre las transacciones de solo lectura de las lecturas locales. */
    private final PlatformTransactionManager transactionManager;

    /** Desafío que abre un nodo de recuperación, rotado sobre el pool de la cohorte. */
    private final RecoveryChallengeResolver recoveryChallenges;

    /** Modalidad del desafío del nodo, para que el alumno elija la pantalla (#377). */
    private final ChallengeTypeResolver challengeTypes;

    /** Si el próximo intento del alumno arriesga una vida, según el Motor (#438). */
    private final FreeAttemptResolver freeAttempts;

    /** Excepciones por alumno: reabren el nodo a uno (ventana e intentos). */
    private final StudentNodeExceptionRepository exceptions;

    /** Records the node as started when the Engine's gate approves. */
    private final NodeAttemptStartRecorder attemptStarts;

    /** Reconcilia challenge_published con el Motor cuando el nodo encendido figura sin publicar. */
    private final ChallengePublicationService challengePublication;

    /**
     * Nodo a evaluar, con lo que hay que resolver antes de cerrar la transacción.
     * @param node nodo vigente de la cohorte
     * @param visible si ninguna unidad que lo contiene está oculta
     */
    private record GateTarget(NodeEntity node, boolean visible) {
    }

    /**
     * Gate del Motor: no informa la modalidad, que el Motor ya conoce (#377).
     * @param courseCohortId curso-cohorte consultado
     * @param nodeId nodo consultado
     * @param studentId alumno consultado
     * @return decisión funcional estable para el motor de desafíos
     */
    public GateEvaluation evaluate(UUID courseCohortId, UUID nodeId, UUID studentId) {
        return evaluate(courseCohortId, nodeId, studentId, false, false);
    }

    /**
     * Gate of the Engine: an approval records the node as started (best effort).
     * @param courseCohortId cohort consulted
     * @param nodeId node consulted
     * @param studentId student consulted
     * @param recordStart true for a service identity (the Engine)
     * @return the same decision as the plain evaluate
     */
    public GateEvaluation evaluateForMotor(UUID courseCohortId, UUID nodeId, UUID studentId, boolean recordStart) {
        return evaluate(courseCohortId, nodeId, studentId, false, recordStart);
    }

    /**
     * La misma decisión para el alumno, con la modalidad del desafío (#377).
     * @param courseCohortId curso-cohorte consultado
     * @param nodeId nodo consultado
     * @param studentId alumno autenticado
     * @return decisión funcional con {@code challenge_type}
     */
    public GateEvaluation evaluateForStudent(UUID courseCohortId, UUID nodeId, UUID studentId) {
        return evaluate(courseCohortId, nodeId, studentId, true, false);
    }

    private GateEvaluation evaluate(UUID courseCohortId, UUID nodeId, UUID studentId, boolean forStudent,
                                    boolean recordStart) {
        GateTarget target = inReadOnlyTransaction(status -> targetOf(courseCohortId, nodeId));
        NodeEntity node = target.node();
        // Antes de los bloqueos del nodo: no se describe a quien no está.
        if (forStudent) {
            Optional<GateEvaluation> outsider = outsiderAnswer(courseCohortId, node, studentId);
            if (outsider.isPresent()) {
                return outsider.get();
            }
        }
        StudentNodeExceptionEntity exception = inReadOnlyTransaction(
                status -> exceptions.findByNodeIdAndStudentId(nodeId, studentId).orElse(null));
        boolean isExam = node.getType() == NodeType.EXAM;
        StudentException studentView = StudentExceptionWindow.viewOf(exception);
        Instant effectiveUntil = StudentExceptionWindow.effectiveUntil(node, exception);
        ChallengeParameters parameters = withExceptionRetries(
                parameterResolver.resolve(node, courseParameters.maxRetriesOrNull(courseCohortId)), exception);
        boolean aiAllowed = aiAllowed(node, courseCohortId);
        AiPolicy aiPolicy = AiPolicy.resolve(node.getUsesAi(), node.getAiMode(), node.getAgentLevel(), aiAllowed);
        if (node.isChallengeUnavailable()) {
            // Antes del 403: el nodo está apagado, pero el motivo es la baja (T-32.1).
            return GateEvaluation.blocked(GateReason.CHALLENGE_UNAVAILABLE, node.getChallengeId(),
                    AttemptType.of(node.getType(), node.getLivesPolicy()), node.isMandatory(), courseCohortId, isExam)
                    .withChallengeParameters(parameters)
                    .withAiAllowed(aiAllowed).withAiPolicy(aiPolicy).withAiRoles(AiRoles.toWire(node.getAiRoles()))
                    .withCourseSectionId(node.getSection().getCourseSectionId())
                    .withChallengeType(challengeTypeOf(node, forStudent))
                    .withStudentWindow(studentView, effectiveUntil);
        }
        if (!node.isAvailable()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "node.unavailable", nodeId);
        }
        if (!node.isChallengePublished() && !challengePublication.confirmPublished(node)) {
            // El profesor lo encendió pero el desafío sigue en borrador: abre al publicarse. Antes
            // de dar el 403 se relee al Motor por si se perdió el evento de publicación.
            throw new ApiException(HttpStatus.FORBIDDEN, "node.challenge-not-published", node.getChallengeId());
        }
        try {
            // #438: sin vidas libres, el Motor dice si el próximo intento arriesga una
            // vida, con el mismo allowed_retries que este gate le informa. Si el Motor no
            // responde, el 503 cae abajo como origin_unavailable, igual que otro origen.
            GateEvaluation decision = evaluateAgainstSources(courseCohortId, target, studentId, exception,
                    evaluated -> freeAttempts.nextAttemptIsFree(courseCohortId, studentId, evaluated,
                            parameters.allowedRetries()));
            // A recovery node opens a challenge from the cohort pool, not only its own: the
            // student may have already passed the one the node links.
            if (decision.eligible()) {
                decision = recoveryChallenges.challengeFor(node, studentId)
                        .map(decision::withChallengeId)
                        .orElse(decision);
                if (recordStart && node.getType().supportsChallengeConfig()) {
                    attemptStarts.record(courseCohortId, nodeId, studentId);
                }
            }
            return decision
                    .withChallengeParameters(parameters)
                    .withAiAllowed(aiAllowed).withAiPolicy(aiPolicy).withAiRoles(AiRoles.toWire(node.getAiRoles()))
                    .withCourseSectionId(node.getSection().getCourseSectionId())
                    .withChallengeType(challengeTypeOf(node, forStudent))
                    .withStudentWindow(studentView, effectiveUntil);
        } catch (ApiException e) {
            // Fail-closed (DEC-003): si caen Accounting, Courses o el Motor (#438) sin dato
            // vigente, es un bloqueo con motivo, nunca un 503 ni otro motivo.
            // El resto de los errores (404 de cuenta, 403 de unidad no resuelta,
            // 502 de un rechazo) sigue su camino.
            if (e.getStatusCode().value() != HttpStatus.SERVICE_UNAVAILABLE.value()) {
                throw e;
            }
            log.warn("Gate sin origen disponible para el nodo {}: {}", nodeId, e.getDetailMessageCode());
            return GateEvaluation.blocked(GateReason.ORIGIN_UNAVAILABLE, node.getChallengeId(),
                    AttemptType.of(node.getType(), node.getLivesPolicy()), node.isMandatory(), courseCohortId, isExam)
                    .withChallengeParameters(parameters)
                    .withAiAllowed(aiAllowed).withAiPolicy(aiPolicy).withAiRoles(AiRoles.toWire(node.getAiRoles()))
                    .withCourseSectionId(node.getSection().getCourseSectionId())
                    .withChallengeType(challengeTypeOf(node, forStudent))
                    .withStudentWindow(studentView, effectiveUntil);
        }
    }

    /**
     * Al alumno sin matrícula le da solo el motivo, sin datos del nodo.
     * @param courseCohortId cohorte de la ruta
     * @param node nodo consultado
     * @param studentId alumno del token
     * @return el bloqueo, o vacío si el alumno está en la cohorte
     */
    private Optional<GateEvaluation> outsiderAnswer(UUID courseCohortId, NodeEntity node, UUID studentId) {
        boolean archived = node.getSection().getRoadmap().isArchived();
        AttemptType attemptType = AttemptType.of(node.getType(), node.getLivesPolicy());
        boolean isExam = node.getType() == NodeType.EXAM;
        boolean enrolled;
        try {
            enrolled = archived
                    ? enrollmentResolver.isLocallyEnrolled(courseCohortId, studentId)
                    : enrollmentResolver.ensureEnrolled(courseCohortId, studentId);
        } catch (ApiException e) {
            if (e.getStatusCode().value() != HttpStatus.SERVICE_UNAVAILABLE.value()) {
                throw e;
            }
            log.warn("Gate del alumno sin matrícula confirmada para el nodo {}: {}", node.getId(),
                    e.getDetailMessageCode());
            return Optional.of(GateEvaluation.blocked(GateReason.ORIGIN_UNAVAILABLE, null, attemptType,
                    node.isMandatory(), courseCohortId, isExam));
        }
        if (enrolled) {
            return Optional.empty();
        }
        // Mismo orden que el gate: el curso archivado gana a la matrícula.
        GateReason reason = archived ? GateReason.COURSE_ARCHIVED : GateReason.NOT_ENROLLED;
        return Optional.of(GateEvaluation.blocked(reason, null, attemptType, node.isMandatory(), courseCohortId,
                isExam));
    }

    /**
     * Los intentos de la excepción reemplazan a los del nodo (no se suman). Van sin
     * acotar: el Motor aplica el tope PAR-13 al abrir. Sin ellos, quedan los del nodo.
     * @param parameters parámetros efectivos del nodo
     * @param exception excepción viva del alumno, o null
     * @return los parámetros para el Motor
     */
    private static ChallengeParameters withExceptionRetries(ChallengeParameters parameters,
                                                            StudentNodeExceptionEntity exception) {
        if (parameters == null || exception == null || exception.getAllowedRetries() == null) {
            return parameters;
        }
        return parameters.withAllowedRetries(exception.getAllowedRetries());
    }

    /**
     * Modalidad del desafío, solo si la respuesta la informa (#377).
     * Se llama al armar la decisión: un 403 no lee al Motor.
     * @param node nodo evaluado
     * @param wanted si la respuesta informa la modalidad
     * @return la modalidad, o {@code null}
     */
    private ChallengeType challengeTypeOf(NodeEntity node, boolean wanted) {
        return wanted ? challengeTypes.typeOf(node) : null;
    }

    /**
     * Carga el nodo y resuelve su visibilidad, que recorre unidades perezosas.
     * @param courseCohortId curso-cohorte consultado
     * @param nodeId nodo consultado
     * @return el nodo a evaluar
     * @throws ApiException 404 si no existe en esa cohorte
     */
    private GateTarget targetOf(UUID courseCohortId, UUID nodeId) {
        NodeEntity node = nodes.findById(nodeId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "node.not-found", nodeId));
        UUID nodeCourseId = node.getSection().getRoadmap().getCourseCohortId();
        if (!nodeCourseId.equals(courseCohortId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "node.not-found", nodeId);
        }
        return new GateTarget(node, node.getSection().isVisibleToStudent());
    }

    /**
     * Permiso efectivo de IA del nodo: la cohorte debe habilitarlo en Courses y el
     * nodo no puede apagarlo. Falla cerrado ante una política inaccesible (#332).
     * La marca es tri-estado: {@code false} apaga, {@code null} no restringe.
     * @param node nodo evaluado
     * @param courseCohortId cohorte del nodo
     * @return true solo con ambos permisos vigentes
     */
    private boolean aiAllowed(NodeEntity node, UUID courseCohortId) {
        // Solo un desafío o un examen tienen algo que la IA pueda corregir:
        // una unidad o una lectura nunca la reclaman, aunque la cohorte la
        // habilite.
        if (!node.getType().supportsChallengeConfig()) {
            return false;
        }
        if (Boolean.FALSE.equals(node.getUsesAi())) {
            return false;
        }
        try {
            return courseAiPolicy.isAiEnabled(courseCohortId);
        } catch (CourseAiPolicyUnavailableException e) {
            // Una política inaccesible nunca concede IA: la elegibilidad no cambia.
            log.warn("Gate sin política de IA para la cohorte {}: {}", courseCohortId, e.getDetailMessageCode());
            return false;
        }
    }

    /**
     * @param courseCohortId curso-cohorte consultado
     * @param target nodo ya validado
     * @param studentId alumno consultado
     * @param exception excepción viva del alumno, o null
     * @param nextAttemptFree si el próximo intento no arriesga una vida (#438)
     * @return decisión con matrícula, comisiones y vidas; 503 si un origen cae
     */
    private GateEvaluation evaluateAgainstSources(UUID courseCohortId, GateTarget target, UUID studentId,
                                                  StudentNodeExceptionEntity exception,
                                                  Predicate<NodeEntity> nextAttemptFree) {
        NodeEntity node = target.node();
        boolean archived = node.getSection().getRoadmap().isArchived();
        // Con el curso archivado solo se mira local (igual responde course_archived y
        // no depende de Courses); si no, se reconcilia por lote contra Courses: si
        // Courses no responde, el fallback lanza 503 y nunca se convierte en
        // not_enrolled (HU-48, T9).
        boolean enrolled = archived
                ? enrollmentResolver.isLocallyEnrolled(courseCohortId, studentId)
                : enrollmentResolver.ensureEnrolled(courseCohortId, studentId);
        // Una unidad oculta no se entrega al alumno: el nodo se comporta como
        // inexistente. Archivado y matrícula siguen ganando, en ese orden.
        if (!archived && enrolled && !target.visible()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "node.not-found", node.getId());
        }
        // Las comisiones y las fechas se consultan solo si el alumno llega a
        // esa regla: con el curso archivado o sin matrícula no se llama a
        // Courses ni cambia el motivo. Solo se evalúa la sección: el content_id
        // del nodo es un id de contenido, no el course_activity_id de §3.4.1.
        UnitAccess access = archived || !enrolled ? UnitAccess.ALLOWED
                : groupAccess.accessIncludingDates(courseCohortId, studentId,
                        node.getSection().getCourseSectionId(), null);
        groupAccess.requireResolved(access, node.getId());
        // Las vidas salen de la caché corta del cliente, nunca del último dato
        // conocido de la pantalla de inventario (HU-16 CA3, T-31.4).
        GateEvaluator.Context context = new GateEvaluator.Context(archived, enrolled,
                () -> inventory.fetchLives(courseCohortId, studentId), evaluated -> access)
                .withNextAttemptFree(nextAttemptFree)
                .withStudentException(exception);
        Optional<GateReason> ruleBlock = inReadOnlyTransaction(
                status -> evaluator.ruleBlock(node, studentId, context));
        return evaluator.conclude(node, ruleBlock, context);
    }

    /**
     * La caché de reglas y Neo4j solo atienden transacciones de solo lectura.
     * @param <T> resultado de la lectura
     * @param read lectura local
     * @return lo leído
     */
    private <T> T inReadOnlyTransaction(TransactionCallback<T> read) {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setReadOnly(true);
        return template.execute(read);
    }
}
