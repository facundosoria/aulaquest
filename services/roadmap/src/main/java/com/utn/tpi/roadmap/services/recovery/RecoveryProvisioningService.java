package com.utn.tpi.roadmap.services.recovery;

import com.utn.tpi.roadmap.clients.courses.CourseAiPolicyClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.RecoveryDtos.CandidateView;
import com.utn.tpi.roadmap.dtos.RecoveryDtos.JobView;
import com.utn.tpi.roadmap.dtos.RecoveryDtos.PoolView;
import com.utn.tpi.roadmap.dtos.RecoveryDtos.ReconcileView;
import com.utn.tpi.roadmap.dtos.RecoveryDtos.SkippedSection;
import com.utn.tpi.roadmap.dtos.RecoveryDtos.RotationItem;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RecoveryChallengeCandidateEntity;
import com.utn.tpi.roadmap.entities.RecoveryGenerationJobEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.RecoveryCandidateSource;
import com.utn.tpi.roadmap.models.RecoveryCandidateStatus;
import com.utn.tpi.roadmap.models.RecoveryJobTrigger;
import com.utn.tpi.roadmap.models.RecoveryModality;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RecoveryChallengeCandidateRepository;
import com.utn.tpi.roadmap.repositories.RecoveryGenerationJobRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Crea y mantiene la recuperación de vida de una sección. El nodo de
 * recuperación conserva su desafío ancla; publicar otro desafío solo amplía el
 * pool del que rota {@code RecoveryChallengeResolver}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidCatchingGenericException",
        "PMD.AvoidDuplicateLiterals", "PMD.GodClass"})
public class RecoveryProvisioningService {

    /** Nombre visible del nodo que provisiona el backend. */
    public static final String RECOVERY_NODE_NAME = "Recuperación de vida";

    /** Cantidad máxima de nombres alternativos antes de rendirse. */
    private static final int NAME_ATTEMPTS = 100;

    /** Tope de jobs que muestra el drawer. */
    private static final int MAX_LISTED_JOBS = 20;

    /** Nodos de la sección. */
    private final NodeRepository nodes;

    /** Secciones. */
    private final SectionRepository sections;

    /** Jobs de recuperación. */
    private final RecoveryGenerationJobRepository jobs;

    /** Candidatos del pool. */
    private final RecoveryChallengeCandidateRepository candidates;

    /** Catálogo de desafíos del Motor. */
    private final MotorCatalogClient motorCatalog;

    /** Política de IA de la cohorte. */
    private final CourseAiPolicyClient aiPolicy;

    /** Parámetros de la recuperación. */
    private final RecoveryProperties properties;

    /** Reloj de la aplicación. */
    private final Clock clock;

    /** SSE por curso. */
    private final RecoveryStreamService stream;

    /** Roadmaps, para serializar el alta del nodo con las demás ediciones del grafo. */
    private final RoadmapRepository roadmaps;
    /** Secciones sin decidir porque Courses no respondió; un barrido las reintenta. */
    private final RecoveryProvisionPending pending;

    /**
     * Evalúa un desafío que quedó iniciable. Con IA crea el job; sin IA reutiliza
     * un desafío de la sección y crea el nodo de recuperación en el acto. Corre en
     * su propia transacción: el listener lo invoca después del commit del nodo y
     * unirse a esa transacción ya cerrada dejaría el job o el nodo sin persistir.
     * @param event desafío iniciable
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void handleStartable(ChallengeStartable event) {
        if (event == null || event.sectionId() == null || event.modality() == null || !properties.enabled()) {
            return;
        }
        SectionEntity section = sections.findById(event.sectionId()).orElse(null);
        if (section == null || !canRecover(section)) {
            return;
        }
        if (alreadyProvisioned(section)) {
            return;
        }
        // La política de IA es HTTP a Courses: se lee antes de bloquear el roadmap
        // para que una demora de Courses no frene las ediciones del grafo ni las
        // publicaciones de esa sección. Con el lock tomado se vuelve a contar.
        AiPolicy policy = aiPolicyOf(section);
        if (policy == AiPolicy.UNKNOWN) {
            // Sin política no se decide: ni job ni nodo. Ningún barrido vuelve a emitir este evento, así
            // que la sección queda marcada y RecoveryProvisionSweep la reintenta hasta que Courses responda.
            pending.mark(section.getId(), section.getRoadmap().getOrganizationId());
            return;
        }
        provision(section, event, policy);
    }

    /**
     * Reintenta la recuperación de una sección marcada porque Courses no respondió. La marca se quita
     * cuando la sección ya no necesita nada (ya la tiene, no puede tenerla o no tiene un desafío
     * iniciable, caso en que la dispara el evento de ese desafío) o cuando se decidió; con Courses
     * todavía caído se conserva.
     * @param sectionId sección marcada
     * @return {@code true} si la marca se quitó, {@code false} si sigue pendiente
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean retryPending(UUID sectionId) {
        SectionEntity section = sections.findById(sectionId).orElse(null);
        if (section == null || !properties.enabled() || !canRecover(section) || alreadyProvisioned(section)) {
            pending.clear(sectionId);
            return true;
        }
        ChallengeStartable event = startableOf(section);
        if (event == null) {
            pending.clear(sectionId);
            return true;
        }
        AiPolicy policy = aiPolicyOf(section);
        if (policy == AiPolicy.UNKNOWN) {
            return false;
        }
        provision(section, event, policy);
        pending.clear(sectionId);
        return true;
    }

    /**
     * Crea, bajo el lock del roadmap, el nodo (sin IA) o el job (con IA) de una sección sin recuperación.
     * @param section sección
     * @param event desafío que la dispara
     * @param policy política de IA ya resuelta, nunca UNKNOWN
     * @return qué se creó
     */
    private Provisioned provision(SectionEntity section, ChallengeStartable event, AiPolicy policy) {
        lockRoadmap(section);
        if (alreadyProvisioned(section)) {
            return Provisioned.NONE;
        }
        if (policy == AiPolicy.DISABLED && provisionWithoutAi(section, event)) {
            return Provisioned.NODE;
        }
        // Mientras el flujo práctico automático está oculto, toda recuperación con IA es un
        // cuestionario teórico, aunque el nodo que la dispara sea práctico.
        createJob(section, event, RecoveryJobTrigger.AUTO, RecoveryModality.THEORETICAL);
        return Provisioned.JOB;
    }

    /**
     * Reconcilia el curso: crea la recuperación faltante de cada sección que ya tiene un desafío
     * publicado teórico o práctico. Idempotente; no toca secciones con nodo o job activo.
     * @param courseCohortId cohorte
     * @return cantidades creadas y secciones salteadas con su motivo
     * @throws ApiException 409 si el roadmap está archivado
     */
    // ponytail: una sola transacción por curso, con la lectura de Courses adentro (cacheada por el cliente).
    @Transactional
    public ReconcileView reconcile(UUID courseCohortId) {
        List<RoadmapEntity> courseRoadmaps = roadmaps.findAllByCourseCohortId(courseCohortId);
        if (courseRoadmaps.stream().anyMatch(RoadmapEntity::isArchived)) {
            throw new ApiException(HttpStatus.CONFLICT, "course.archived", courseCohortId);
        }
        if (!properties.enabled()) {
            return new ReconcileView(0, 0, List.of());
        }
        Reconciliation run = new Reconciliation();
        for (RoadmapEntity roadmap : courseRoadmaps) {
            for (SectionEntity section : sections.findByRoadmapOrderBySortOrderAsc(roadmap)) {
                reconcileSection(section, run);
            }
        }
        return run.view();
    }

    /**
     * Decide la recuperación de una sección del curso y lo anota en la corrida.
     * @param section sección
     * @param run lo creado y lo salteado hasta ahora
     */
    private void reconcileSection(SectionEntity section, Reconciliation run) {
        String blocked = blockedReasonOf(section);
        if (blocked != null) {
            run.skip(section, blocked);
            return;
        }
        ChallengeStartable event = startableOf(section);
        if (event == null) {
            run.skip(section, "no-published-challenge");
            return;
        }
        // La política de IA es la del curso: se lee una vez y vale para las demás secciones.
        AiPolicy policy = run.policyOr(() -> aiPolicyOf(section));
        if (policy == AiPolicy.UNKNOWN) {
            run.skip(section, "courses-unavailable");
            return;
        }
        Provisioned result = provision(section, event, policy);
        if (result == Provisioned.NONE) {
            String reason = provisionedReason(section);
            run.skip(section, reason == null ? "has-recovery" : reason);
        } else {
            run.created(result);
        }
    }

    /**
     * Por qué no se decide la recuperación de una sección: ya la tiene o no puede tenerla.
     * @param section sección
     * @return el motivo, o {@code null} si hay que decidirla
     */
    private String blockedReasonOf(SectionEntity section) {
        String provisioned = provisionedReason(section);
        if (provisioned != null) {
            return provisioned;
        }
        return canRecover(section) ? null : "section-hidden";
    }

    private ChallengeStartable startableOf(SectionEntity section) {
        for (RecoveryModality modality : RecoveryModality.values()) {
            UUID challengeId = reusableChallenge(section.getId(), modality);
            if (challengeId != null) {
                return new ChallengeStartable(section.getRoadmap().getCourseCohortId(),
                        section.getRoadmap().getId(), section.getId(), null, challengeId, modality);
            }
        }
        return null;
    }

    /**
     * Comprueba en el Motor que el desafío esté publicado y sea de la modalidad.
     * @param job job que va a publicar
     * @param challengeId desafío elegido
     * @throws ApiException 4xx si el desafío no sirve, 5xx si el Motor no responde
     */
    public void requirePublishable(RecoveryGenerationJobEntity job, UUID challengeId) {
        // Se llama sin transacción: es HTTP y no debe retener una conexión de la
        // base. 400 sin desafío o con otro tipo, 404 si el Motor no lo conoce y
        // 409 si no está publicado.
        requireChallengeId(job, challengeId);
        MotorChallengeDetail detail = motorCatalog.findChallenge(challengeId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "node.challenge-unknown", challengeId));
        if (!detail.isPublished()) {
            throw new ApiException(HttpStatus.CONFLICT, "node.challenge-not-published", challengeId);
        }
        if (detail.nodeType() != null && detail.nodeType() != job.getModality().nodeType()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "node.challenge-type-mismatch", challengeId);
        }
    }

    /**
     * Suma el desafío al pool y crea el nodo de recuperación si faltaba. No
     * consulta al Motor: el llamador debe pasar antes por {@link #requirePublishable}.
     * @param job job que publica
     * @param challengeId desafío ya validado con {@link #requirePublishable}
     * @param title título visible, opcional
     * @param reviewer docente que publica
     * @return resultado de la publicación
     */
    public PublishOutcome publish(RecoveryGenerationJobEntity job, UUID challengeId, String title, UUID reviewer) {
        // Si la sección no tenía nodo de recuperación, lo crea con este desafío
        // como ancla; si ya tenía, no toca el ancla. Solo escribe en la base: el
        // llamador ya validó el desafío con requirePublishable. Bloquea el roadmap
        // antes de contar los nodos, así dos publicaciones simultáneas no dejan
        // dos nodos de recuperación en la sección.
        requireChallengeId(job, challengeId);
        SectionEntity section = requireSection(job.getSectionId());
        lockRoadmap(section);
        Instant now = clock.instant();
        RecoveryChallengeCandidateEntity candidate = candidates
                .findBySectionIdAndChallengeId(job.getSectionId(), challengeId)
                .orElseGet(() -> candidates.save(RecoveryChallengeCandidateEntity.of(
                        job.getCourseCohortId(), job.getRoadmapId(), job.getSectionId(), job.getId(),
                        challengeId, title, job.getModality(), RecoveryCandidateSource.GENERATED,
                        RecoveryCandidateStatus.DRAFT, now)));
        if (candidate.getStatus() == RecoveryCandidateStatus.ARCHIVED) {
            throw new ApiException(HttpStatus.CONFLICT, "recovery.candidate-archived", challengeId);
        }
        if (title != null && !title.isBlank()) {
            candidate.setTitle(title.trim());
        }
        candidate.setJobId(job.getId());
        candidate.publish(now);
        boolean created = createRecoveryNodeIfMissing(section, job.getModality(), challengeId);
        Map<String, Object> payload = new java.util.HashMap<>();
        payload.put("section_id", job.getSectionId());
        payload.put("challenge_id", challengeId);
        payload.put("candidate_id", candidate.getId());
        stream.publish(job.getCourseCohortId(),
                created ? "recovery_node_created" : "recovery_candidate_added", payload);
        stream.publish(job.getCourseCohortId(), "roadmap_section_changed",
                Map.of("section_id", job.getSectionId()));
        return new PublishOutcome(created, recoveryNodeId(job.getSectionId()), challengeId, candidate.getId());
    }

    /**
     * Drawer de recuperación de una sección.
     * @param sectionId sección
     * @return nodo, jobs, candidatos y rotación
     */
    @Transactional(readOnly = true)
    public PoolView pool(UUID sectionId) {
        SectionEntity section = requireSection(sectionId);
        List<NodeEntity> recoveryNodes = nodes.findRecoveryNodesBySectionId(sectionId);
        NodeEntity recovery = recoveryNodes.isEmpty() ? null : recoveryNodes.get(0);
        UUID activeChallengeId = recovery == null ? null : recovery.getChallengeId();
        List<RotationItem> rotation = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        List<NodeEntity> challengeNodes = nodes.findChallengeNodesBySectionId(sectionId);
        List<RecoveryChallengeCandidateEntity> candidateEntities = candidates
                .findBySectionIdAndStatusNotOrderByCreatedAtAsc(sectionId, RecoveryCandidateStatus.DISCARDED);
        if (recovery != null && activeChallengeId != null) {
            rotation.add(new RotationItem(activeChallengeId,
                    activeTitle(recovery, challengeNodes, candidateEntities),
                    RecoveryModality.of(recovery.getType()), recovery.getId(), null, "NODE", "ACTIVE"));
            seen.add(activeChallengeId);
        }
        for (NodeEntity node : challengeNodes) {
            if (node.getChallengeId() == null || !seen.add(node.getChallengeId())) {
                continue;
            }
            rotation.add(new RotationItem(node.getChallengeId(), node.getName(),
                    RecoveryModality.of(node.getType()), node.getId(), null, "NODE", "ROTATION"));
        }
        for (RecoveryChallengeCandidateEntity candidate : candidateEntities) {
            if (!seen.add(candidate.getChallengeId())) {
                continue;
            }
            rotation.add(new RotationItem(candidate.getChallengeId(), candidate.getTitle(),
                    candidate.getType(), null, candidate.getId(), candidate.getSource().name(),
                    candidate.getStatus() == RecoveryCandidateStatus.PUBLISHED ? "ROTATION" : "DRAFT"));
        }
        List<JobView> jobViews = jobs.findBySectionIdOrderByCreatedAtDesc(sectionId).stream()
                .limit(MAX_LISTED_JOBS)
                .map(job -> JobView.of(job, clock.instant()))
                .toList();
        List<CandidateView> candidateViews = candidateEntities.stream().map(CandidateView::of).toList();
        return new PoolView(sectionId, section.getName(),
                recovery == null ? null : recovery.getId(), activeChallengeId,
                jobViews, candidateViews, rotation);
    }

    /**
     * Título con el que se muestra el desafío activo: el de su nodo de la sección o el de su candidato, y el
     * nombre del nodo de recuperación si no hay otro. Así el desafío que está activo no pierde su nombre ni se
     * confunde con el ancla.
     * @param recovery nodo de recuperación
     * @param challengeNodes nodos con desafío de la sección
     * @param candidateEntities candidatos de la sección
     * @return título a mostrar
     */
    private static String activeTitle(NodeEntity recovery, List<NodeEntity> challengeNodes,
            List<RecoveryChallengeCandidateEntity> candidateEntities) {
        UUID challengeId = recovery.getChallengeId();
        return challengeNodes.stream()
                .filter(node -> !Objects.equals(node.getId(), recovery.getId())
                        && challengeId.equals(node.getChallengeId()))
                .map(NodeEntity::getName)
                .filter(name -> name != null && !name.isBlank())
                .findFirst()
                .or(() -> candidateEntities.stream()
                        .filter(candidate -> challengeId.equals(candidate.getChallengeId()))
                        .map(RecoveryChallengeCandidateEntity::getTitle)
                        .filter(title -> title != null && !title.isBlank())
                        .findFirst())
                .orElse(recovery.getName());
    }

    /**
     * Sección por id, con 404 del contrato.
     * @param sectionId sección
     * @return la sección
     */
    @Transactional(readOnly = true)
    public SectionEntity requireSection(UUID sectionId) {
        return sections.findById(sectionId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "section.not-found", sectionId));
    }

    /**
     * Busca un desafío de la sección de la modalidad pedida.
     * @param sectionId sección
     * @param modality modalidad
     * @return el desafío, o null si no hay
     */
    @Transactional(readOnly = true)
    public UUID reusableChallenge(UUID sectionId, RecoveryModality modality) {
        return nodes.findChallengeNodesBySectionId(sectionId).stream()
                .filter(node -> node.isAvailable() && node.isChallengePublished() && !node.isChallengeUnavailable())
                .filter(node -> RecoveryModality.of(node.getType()) == modality)
                .map(NodeEntity::getChallengeId)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    /**
     * Crea un job manual para "Nuevo desafío" del drawer.
     * @param sectionId sección
     * @param modality modalidad elegida por el llamador
     * @param professorId docente que lo pide
     * @return el job activo, nuevo o existente
     */
    @Transactional
    public RecoveryGenerationJobEntity createManualJob(UUID sectionId, RecoveryModality modality, UUID professorId) {
        SectionEntity section = requireSection(sectionId);
        if (!canRecover(section)) {
            throw new ApiException(HttpStatus.CONFLICT, "course.archived", section.getRoadmap().getCourseCohortId());
        }
        return jobs.findFirstBySectionIdAndActiveSlotIsNotNullOrderByCreatedAtDesc(sectionId)
                .orElseGet(() -> createJob(section,
                        new ChallengeStartable(section.getRoadmap().getCourseCohortId(),
                                section.getRoadmap().getId(), sectionId, null, null, modality),
                        RecoveryJobTrigger.MANUAL, modality));
    }

    /**
     * Por qué una sección ya no se aprovisiona: tiene su recuperación (nodo o job activo) o el docente
     * la borró. Un reconcile no repone la borrada: el docente quiso que no hubiera recuperación.
     * @param section sección
     * @return {@code has-recovery}, {@code recovery-deleted} o null si no está aprovisionada
     */
    private String provisionedReason(SectionEntity section) {
        if (nodes.countRecoveryNodesInSection(section.getId()) > 0
                || jobs.existsBySectionIdAndActiveSlotIsNotNull(section.getId())) {
            return "has-recovery";
        }
        return nodes.countDeletedRecoveryNodesInSection(section.getId()) > 0 ? "recovery-deleted" : null;
    }

    private boolean alreadyProvisioned(SectionEntity section) {
        return nodes.countRecoveryNodesInSection(section.getId()) > 0
                || nodes.countDeletedRecoveryNodesInSection(section.getId()) > 0
                || jobs.existsBySectionIdAndActiveSlotIsNotNull(section.getId());
    }

    private boolean provisionWithoutAi(SectionEntity section, ChallengeStartable event) {
        UUID challengeId = event.challengeId() != null
                ? event.challengeId()
                : reusableChallenge(section.getId(), event.modality());
        if (challengeId == null) {
            return false;
        }
        boolean created = createRecoveryNodeIfMissing(section, event.modality(), challengeId);
        if (created) {
            stream.publish(section.getRoadmap().getCourseCohortId(), "recovery_node_created",
                    Map.of("section_id", section.getId(), "challenge_id", challengeId));
            stream.publish(section.getRoadmap().getCourseCohortId(), "roadmap_section_changed",
                    Map.of("section_id", section.getId()));
        }
        return created;
    }

    private RecoveryGenerationJobEntity createJob(SectionEntity section, ChallengeStartable event,
                                                  RecoveryJobTrigger trigger, RecoveryModality modality) {
        Instant now = clock.instant();
        RecoveryGenerationJobEntity job = RecoveryGenerationJobEntity.queued(
                section.getRoadmap().getCourseCohortId(), section.getRoadmap().getId(), section.getId(),
                event.nodeId(), event.challengeId(), trigger, modality, now);
        RecoveryGenerationJobEntity saved = jobs.save(job);
        stream.publish(saved.getCourseCohortId(), "recovery_job_updated", JobView.of(saved, now));
        return saved;
    }

    // Same lock as the graph edits in GraphService: with the roadmap row held until the
    // commit, whoever arrives second sees the node the first one created.
    private void lockRoadmap(SectionEntity section) {
        roadmaps.findByIdForUpdate(section.getRoadmap().getId());
    }

    private static void requireChallengeId(RecoveryGenerationJobEntity job, UUID challengeId) {
        if (challengeId == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "recovery.challenge-required", job.getId());
        }
    }

    private boolean createRecoveryNodeIfMissing(SectionEntity section, RecoveryModality modality, UUID challengeId) {
        if (nodes.countRecoveryNodesInSection(section.getId()) > 0) {
            return false;
        }
        NodeEntity node = new NodeEntity();
        node.setSection(section);
        node.setType(modality.nodeType());
        node.setName(recoveryNodeName(section));
        node.setSortOrder(nodes.maxSortOrderInSection(section.getId()) + 1);
        node.setChallengeId(challengeId);
        node.setMandatory(true);
        node.setLivesPolicy(LivesPolicy.RECOVERY);
        node.setAvailable(true);
        node.setChallengeUnavailable(false);
        // The challenge comes from a startable node or from the published pool.
        node.setChallengePublished(true);
        nodes.save(node);
        log.info("Nodo de recuperación creado en la sección {} con el desafío {}", section.getId(), challengeId);
        return true;
    }

    private String recoveryNodeName(SectionEntity section) {
        if (!nodes.existsBySectionAndNameIgnoreCase(section, RECOVERY_NODE_NAME)) {
            return RECOVERY_NODE_NAME;
        }
        for (int suffix = 2; suffix < NAME_ATTEMPTS; suffix++) {
            String candidate = RECOVERY_NODE_NAME + " (" + suffix + ")";
            if (!nodes.existsBySectionAndNameIgnoreCase(section, candidate)) {
                return candidate;
            }
        }
        return RECOVERY_NODE_NAME + " (" + NAME_ATTEMPTS + ")";
    }

    private UUID recoveryNodeId(UUID sectionId) {
        return nodes.findRecoveryNodesBySectionId(sectionId).stream()
                .map(NodeEntity::getId)
                .findFirst()
                .orElse(null);
    }

    private static boolean canRecover(SectionEntity section) {
        RoadmapEntity roadmap = section.getRoadmap();
        // Una sección oculta también recibe su recuperación: cuando el docente la muestre ya la tiene, y
        // mientras tanto el alumno no la ve porque el nodo hereda la visibilidad de su sección.
        return roadmap != null && !roadmap.isArchived() && !roadmap.isHidden();
    }

    private AiPolicy aiPolicyOf(SectionEntity section) {
        if (!properties.autoProvisionWithoutAi()) {
            return AiPolicy.ENABLED;
        }
        UUID courseCohortId = section.getRoadmap().getCourseCohortId();
        try {
            return aiPolicy.isAiEnabled(courseCohortId) ? AiPolicy.ENABLED : AiPolicy.DISABLED;
        } catch (RuntimeException unavailable) {
            // Sin política no se decide: ni job ni nodo hasta que Courses responda.
            log.warn("Courses no respondió la política de IA de {}: se reintenta en el próximo barrido ({})",
                    courseCohortId, unavailable.getMessage());
            return AiPolicy.UNKNOWN;
        }
    }

    /** Política de IA del curso tal como la informó Courses. */
    private enum AiPolicy {
        /** IA habilitada. */
        ENABLED,
        /** IA deshabilitada. */
        DISABLED,
        /** Courses no respondió. */
        UNKNOWN
    }

    /** Qué recuperación tiene ya la sección. */
    private enum Provisioned {
        /** Un nodo de recuperación. */
        NODE,
        /** Un job de generación. */
        JOB,
        /** Ninguna. */
        NONE
    }

    /** Lo que va dejando una corrida de {@link #reconcile}. */
    private static final class Reconciliation {

        /** Secciones salteadas, con su motivo. */
        private final List<SkippedSection> skipped = new ArrayList<>();

        /** Política de IA del curso, resuelta la primera vez que hace falta. */
        private AiPolicy policy;

        /** Nodos de recuperación creados. */
        private int nodes;

        /** Jobs de generación creados. */
        private int jobs;

        /**
         * Política de IA del curso.
         * @param resolver cómo leerla si todavía no se leyó
         * @return la política
         */
        AiPolicy policyOr(Supplier<AiPolicy> resolver) {
            if (policy == null) {
                policy = resolver.get();
            }
            return policy;
        }

        /**
         * Anota una sección salteada.
         * @param section sección
         * @param reason motivo
         */
        void skip(SectionEntity section, String reason) {
            skipped.add(new SkippedSection(section.getId(), reason));
        }

        /**
         * Cuenta lo que se creó en una sección.
         * @param result nodo o job creado
         */
        void created(Provisioned result) {
            if (result == Provisioned.NODE) {
                nodes++;
            } else if (result == Provisioned.JOB) {
                jobs++;
            }
        }

        /**
         * Resultado de la corrida.
         * @return cantidades creadas y secciones salteadas
         */
        ReconcileView view() {
            return new ReconcileView(nodes, jobs, skipped);
        }
    }

    /**
     * Resultado de publicar una recuperación.
     *
     * @param nodeCreated si creó el nodo de recuperación
     * @param nodeId nodo de recuperación, si existe
     * @param challengeId desafío publicado
     * @param candidateId candidato del pool
     */
    public record PublishOutcome(boolean nodeCreated, UUID nodeId, UUID challengeId, UUID candidateId) {
    }
}
