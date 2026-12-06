package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.CourseAiPolicyClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GateDtos.NodeAiPolicy;
import com.utn.tpi.roadmap.dtos.GraphDtos.AiSettings;
import com.utn.tpi.roadmap.dtos.GraphDtos.MandatoryResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodePatch;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.PrerequisiteResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.RoadmapResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.RulesRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.RulesResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionPatch;
import com.utn.tpi.roadmap.dtos.GraphDtos.UsesAiRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRulesRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRulesResponse;
import com.utn.tpi.roadmap.dtos.RuleDto;
import com.utn.tpi.roadmap.entities.BadgeEntity;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.graph.read.GraphReadSwitch;
import com.utn.tpi.roadmap.graph.read.Neo4jRoadmapReader;
import com.utn.tpi.roadmap.models.AiPolicy;
import com.utn.tpi.roadmap.models.AiRoles;
import com.utn.tpi.roadmap.models.AiRolesRequest;
import com.utn.tpi.roadmap.models.DifficultyKey;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.ItemEffects;
import com.utn.tpi.roadmap.models.Node;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.models.ResourceType;
import com.utn.tpi.roadmap.models.Roadmap;
import com.utn.tpi.roadmap.models.Section;
import com.utn.tpi.roadmap.models.SectionSource;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.repositories.BadgeRepository;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.rules.RuleElementType;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.models.RecoveryModality;
import com.utn.tpi.roadmap.services.recovery.RecoveryGenerationJobService;
import com.utn.tpi.roadmap.services.recovery.RecoveryPolicyGuard;
import com.utn.tpi.roadmap.services.recovery.RecoveryProperties;
import com.utn.tpi.roadmap.services.recovery.RecoveryStartability;
import com.utn.tpi.roadmap.services.recovery.RecoveryTriggerEvents;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Editor del grafo. Editable aun publicado y en uso (RF-CUR-05).
 * Solo lectura si el curso se archivó (RF-CUR-09).
 */
// El editor concentra las operaciones del grafo.
@SuppressWarnings({"PMD.GodClass", "PMD.CommentSize"})
@Service
@RequiredArgsConstructor
public class GraphService {

    /** Clave del error de nodo inexistente. */
    private static final String NODE_NOT_FOUND = "node.not-found";

    /** Repositorio de roadmaps. */
    private final RoadmapRepository roadmaps;

    /** Repositorio de secciones. */
    private final SectionRepository sections;

    /** Repositorio de nodos. */
    private final NodeRepository nodes;

    /** Insignias, que se dan de baja con el nodo que se gana. */
    private final BadgeRepository badges;

    /** Validaciones del editor (HU-01, T-01.1). */
    private final GraphValidator validator;

    /** Escritura de aristas de prerrequisito (HU-01, T-01.3). */
    private final PrerequisiteEditor editor;

    /** Escritura de requisitos de unidad. */
    private final SectionPrerequisiteEditor sectionEditor;

    /** Prerrequisitos vigentes de cada nodo, para las respuestas (HU-13). */
    private final PrerequisiteReader reader;

    /** Requisitos vigentes de cada unidad, para las respuestas. */
    private final SectionPrerequisiteReader sectionReader;

    /** Log de edición de nodos (HU-41, CA6, T-41.4). */
    private final NodeEditLogService editLog;

    /** Ruta a roadmap: principal del curso (HT-17, T-17.2). */
    private final RoadmapResolver resolver;

    /** Reglas de desbloqueo como árbol AND/OR (HU-58 y HU-59). */
    private final UnlockRuleService unlockRules;

    /** Elegibilidad de las hojas: opcionales, fronteras y cruces de nivel. */
    private final RuleLeafEligibility ruleLeaves;

    /** Ciclos del grafo mezclado de nodos y secciones. */
    private final DependencyGraphService dependencies;

    /** Inicio y fin de cada unidad nueva (HU-64, T-64.1). */
    private final BoundaryNodeService boundaryNodes;

    /** Lo que el inicio y el fin no admiten (HU-64, T-64.1). */
    private final BoundaryNodeGuard boundaryGuard;

    /** Padre, nivel y baja de las subsecciones (HU-58 CA6, T-58.2). */
    private final SubsectionGuard subsectionGuard;

    /** Que ninguna baja deje nodos sin camino desde el inicio (HU-64, T-64.2). */
    private final RoadmapStructureValidator structureValidator;

    /** Si el roadmap se puede leer de Neo4j en este pedido (T-18.6). */
    private final GraphReadSwitch graphRead;

    /** El roadmap del editor leído de Neo4j (T-18.6). */
    private final Neo4jRoadmapReader neo4jRoadmaps;

    /** Política de IA de la cohorte en Courses (#332). */
    private final CourseAiPolicyClient courseAiPolicy;

    /** Approved nodes: a node baja drops the approval and keeps the XP. */
    private final CompletedNodeRepository completedNodes;

    /** Aprobados del mismo desafío en otros nodos del roadmap (#471). */
    private final ChallengeApprovals challengeApprovals;

    /** Bloqueo de los ajustes de IA de un nodo con intentos cerrados. */
    private final NodeAiLock nodeAiLock;

    /** Disparador de la recuperación automática de vida. */
    private final RecoveryTriggerEvents recoveryEvents;

    /** El nodo de recuperación lo crea el backend, no el editor. */
    private final RecoveryProperties recoveryProperties;

    /** Cancela los jobs de recuperación al borrar el nodo. */
    private final RecoveryGenerationJobService recoveryJobs;

    /**
     * Roadmap principal de una cohorte, con los prerrequisitos de cada nodo.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return el roadmap con secciones y nodos
     */
    @Transactional(readOnly = true)
    public RoadmapResponse getRoadmap(UUID courseCohortId) {
        return getRoadmap(resolver.ofCourse(courseCohortId));
    }

    /**
     * Roadmap ya resuelto por la ruta (T-17.2), con los prerrequisitos de cada nodo.
     * @param ref roadmap principal del curso o pedido por id
     * @return el roadmap con secciones y nodos
     */
    @Transactional(readOnly = true)
    public RoadmapResponse getRoadmap(RoadmapRef ref) {
        Optional<RoadmapResponse> fromNeo4j = graphRead.fromNeo4j(ref.requireRoadmapId(),
                () -> neo4jRoadmaps.roadmap(ref.requireRoadmapId()));
        if (fromNeo4j.isPresent()) {
            return withAiLocks(fromNeo4j.get());
        }
        Roadmap roadmap = roadmaps.findById(ref.requireRoadmapId())
                .orElseThrow(ref::notFound)
                .toModel();
        List<Node> roadmapNodes = roadmap.getSections().stream()
                .flatMap(section -> section.getNodes().stream())
                .toList();
        List<UUID> nodeIds = roadmapNodes.stream().map(Node::getId).toList();
        List<UUID> sectionIds = roadmap.getSections().stream()
                .map(Section::getId)
                .toList();
        Map<UUID, List<UUID>> nodePrerequisites = reader.prerequisitesOf(nodeIds);
        Map<UUID, List<UUID>> sectionPrerequisites = sectionReader.prerequisitesOf(sectionIds);
        Map<UUID, RuleDto> rules = new HashMap<>(unlockRules.nodeRulesOf(roadmapNodes, nodePrerequisites));
        rules.putAll(unlockRules.sectionRulesOf(roadmap.getSections(), sectionPrerequisites));
        return RoadmapResponse.from(roadmap, nodePrerequisites, sectionPrerequisites, rules)
                .markingAiLocked(nodeAiLock.lockedAmong(nodeIds));
    }

    private RoadmapResponse withAiLocks(RoadmapResponse response) {
        List<UUID> nodeIds = new ArrayList<>();
        collectNodeIds(response.sections(), nodeIds);
        return response.markingAiLocked(nodeAiLock.lockedAmong(nodeIds));
    }

    private static void collectNodeIds(List<SectionResponse> sectionList, List<UUID> into) {
        for (SectionResponse section : sectionList) {
            section.nodes().forEach(node -> into.add(node.id()));
            collectNodeIds(section.subsections(), into);
        }
    }

    /**
     * Agrega una sección; crea el roadmap de la cohorte si no existía.
     * Valida el nombre (T-01.1) y desplaza las posiciones ocupadas en la
     * misma transacción, serializada por cohorte (T-01.2).
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param req datos de la sección
     * @return la sección creada
     */
    @Transactional
    public SectionResponse createSection(UUID courseCohortId, SectionRequest req) {
        return createSection(resolver.ofCourse(courseCohortId), req);
    }

    /**
     * Agrega una sección al roadmap resuelto por la ruta (T-17.2). Por curso y
     * sin principal, crea el roadmap; por id, el roadmap tiene que existir.
     * @param ref roadmap principal del curso o pedido por id
     * @param req datos de la sección
     * @return la sección creada
     */
    @Transactional
    public SectionResponse createSection(RoadmapRef ref, SectionRequest req) {
        RoadmapEntity roadmap = ref.roadmapId() == null && !ref.byRoadmap()
                ? createPrimary(ref.courseCohortId())
                : roadmaps.findById(ref.requireRoadmapId()).orElseThrow(ref::notFound);
        validateEditable(roadmap);
        SectionEntity parent = req.parentSectionId() == null ? null
                : subsectionGuard.requireParent(roadmap, req.parentSectionId());
        validator.requireUniqueSectionName(roadmap, null, req.name());
        validator.requireAvailabilityWindow(null, req.availableFrom(), req.availableUntil());
        roadmaps.findByIdForUpdate(roadmap.getId());
        SectionEntity section = new SectionEntity();
        section.setRoadmap(roadmap);
        section.setParentSection(parent);
        shiftSections(section, null, req.sortOrder());
        SectionEntity saved = sections.save(apply(section, req));
        if (parent != null) {
            parent.getSubsections().add(saved);
        }
        boundaryNodes.addTo(saved);
        return toResponse(saved);
    }

    /**
     * Crea el roadmap de un curso que todavía no tiene: es el primero, así
     * que queda principal (HT-17).
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return el roadmap creado
     */
    private RoadmapEntity createPrimary(UUID courseCohortId) {
        RoadmapEntity created = new RoadmapEntity();
        created.setCourseCohortId(courseCohortId);
        created.setPrimary(true);
        created.setName(RoadmapEntity.PRIMARY_NAME);
        return roadmaps.save(created);
    }

    /**
     * Edita una sección.
     * @param sectionId sección
     * @param req datos nuevos
     * @return la sección editada
     */
    @Transactional
    public SectionResponse updateSection(UUID sectionId, SectionRequest req) {
        SectionEntity section = editableSection(sectionId);
        subsectionGuard.requireSameParent(section, req.parentSectionId());
        validator.requireUniqueSectionName(section.getRoadmap(), sectionId, req.name());
        validator.requireAvailabilityWindow(sectionId, req.availableFrom(), req.availableUntil());
        roadmaps.findByIdForUpdate(section.getRoadmap().getId());
        moveSection(section, req.sortOrder());
        return toResponse(apply(section, req));
    }

    /**
     * Edita parcialmente una sección: null no toca el campo (T-01.1).
     * @param sectionId sección
     * @param req cambios
     * @return la sección editada
     */
    @Transactional
    public SectionResponse patchSection(UUID sectionId, SectionPatch req) {
        SectionEntity section = editableSection(sectionId);
        if (req.isVisible() != null && section.getRoadmap().getSectionSource() == SectionSource.COURSE) {
            throw new ApiException(HttpStatus.CONFLICT, "section.visibility-from-courses");
        }
        if (req.name() != null) {
            validator.requireUniqueSectionName(section.getRoadmap(), sectionId, req.name());
            section.setName(req.name());
        }
        if (req.sortOrder() != null) {
            roadmaps.findByIdForUpdate(section.getRoadmap().getId());
            moveSection(section, req.sortOrder());
        }
        if (req.biome() != null) {
            section.setBiome(req.biome());
        }
        if (req.isVisible() != null) {
            section.setVisible(req.isVisible());
        }
        return toResponse(section);
    }

    /**
     * Baja lógica de una sección y sus nodos.
     * La baja deja el hueco de posición: no se renumera (T-01.2).
     * Las aristas planas que exigían la unidad o sus nodos se dan de baja con
     * ellos; las hojas de reglas guardadas quedan, para no perder desbloqueos.
     * Una unidad con subsecciones vigentes no se da de baja (409, T-58.2).
     * @param sectionId sección
     */
    @Transactional
    public void deleteSection(UUID sectionId) {
        SectionEntity section = editableSection(sectionId);
        subsectionGuard.requireNoSubsections(section);
        RoadmapEntity roadmap = section.getRoadmap();
        roadmaps.findByIdForUpdate(roadmap.getId());
        // Read from the database: the loaded collection may miss a node added in the same session.
        List<NodeEntity> sectionNodes = nodes.findBySectionOrderBySortOrderAsc(section);
        List<UUID> nodeIds = sectionNodes.stream().map(NodeEntity::getId).toList();
        // La unidad se lleva sus nodos: tampoco puede llevarse el último de recuperación.
        validator.requireRecoveryNodeKeptOnSectionDelete(roadmap, nodeIds);
        Instant deletedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        editor.giveUpTouching(nodeIds, sectionId, deletedAt);
        sectionEditor.giveUpTouching(List.of(sectionId), sectionId, deletedAt);
        structureValidator.requireNoNodeLosesItsPath(roadmap, nodeIds);
        sectionNodes.forEach(node -> node.softDelete(deletedAt));
        completedNodes.softDeleteByNodeIds(nodeIds);
        retireBadgesOf(nodeIds);
        section.softDelete(deletedAt);
    }

    /**
     * Agrega un nodo a una sección.
     * Valida nombre, desafío y posición igual que la edición (T-01.1, T-01.2).
     * @param sectionId sección
     * @param req datos del nodo
     * @return el nodo creado
     */
    @Transactional
    public NodeResponse createNode(UUID sectionId, NodeRequest req) {
        return createNode(sectionId, req, (UUID) null);
    }

    /**
     * Agrega un nodo validando el desafío con el profesor autenticado
     * (HU-47): existe, PUBLISHED, del profesor y de tipo compatible.
     * @param sectionId sección
     * @param req datos del nodo
     * @param professorId profesor autenticado
     * @return el nodo creado
     */
    @Transactional
    public NodeResponse createNode(UUID sectionId, NodeRequest req, UUID professorId) {
        return doCreateNode(sectionId, req, true, professorId);
    }

    /**
     * Alta de nodo; sin validar el desafío si ya lo resolvió el llamante.
     * @param sectionId sección
     * @param req datos del nodo
     * @param validateChallenge false si el desafío ya viene del Motor
     * @return el nodo creado
     */
    @Transactional
    public NodeResponse createNode(UUID sectionId, NodeRequest req, boolean validateChallenge) {
        return doCreateNode(sectionId, req, validateChallenge, null);
    }

    private NodeResponse doCreateNode(UUID sectionId, NodeRequest req, boolean validateChallenge, UUID professorId) {
        return doCreateNode(sectionId, req, validateChallenge, professorId, false);
    }

    /**
     * Clones a challenge node after the controller has checked write access to both cohorts.
     * @param sectionId target section
     * @param sourceCourseId source cohort asserted by the caller
     * @param sourceNodeId node whose challenge may be reused
     * @param req copied target node data
     * @param professorId authenticated teacher
     * @return created node
     */
    @Transactional
    public NodeResponse cloneChallengeNode(UUID sectionId, UUID sourceCourseId, UUID sourceNodeId,
                                           NodeRequest req, UUID professorId) {
        NodeEntity source = nodes.findById(sourceNodeId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, NODE_NOT_FOUND, sourceNodeId));
        UUID actualSourceCourseId = source.getSection().getRoadmap().getCourseCohortId();
        if (!Objects.equals(sourceCourseId, actualSourceCourseId)
                || !source.getType().isChallenge()
                || !Objects.equals(source.getChallengeId(), req.challengeId())
                || source.getType() != req.type()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "node.clone-source-mismatch", sourceNodeId);
        }
        return doCreateNode(sectionId, req, true, professorId, true);
    }

    private NodeResponse doCreateNode(UUID sectionId, NodeRequest req, boolean validateChallenge,
                                      UUID professorId, boolean sourceOwnershipAuthorized) {
        SectionEntity section = editableSection(sectionId);
        boundaryGuard.requireCreatable(req.type());
        validator.requireAiRolesKnown(AiRolesRequest.of(req.aiRoles()));
        requireAiAvailableForRoles(section.getRoadmap().getCourseCohortId(), AiRolesRequest.of(req.aiRoles()), null);
        validator.requireUniqueNodeName(section, null, req.name());
        Optional<MotorChallengeDetail> challenge = validateChallenge
                ? sourceOwnershipAuthorized
                        ? validator.requireKnownChallengeForClone(null, req.type(), req.challengeId(), professorId,
                                section.getRoadmap().getCourseCohortId())
                        : validator.requireKnownChallenge(null, req.type(), req.challengeId(), professorId,
                                section.getRoadmap().getCourseCohortId())
                : Optional.empty();
        if (validateChallenge) {
            RecoveryPolicyGuard.requireAllowed(recoveryProperties.systemManaged(), null, null,
                    req.livesPolicyOrDefault());
        }
        if (req.contentId() != null) {
            if (req.type() != NodeType.CONTENT) {
                throw new ApiException(HttpStatus.CONFLICT, "node.not-content", req.contentId());
            }
            // Misma transacción del alta: el material se valida antes del lock y del save.
            validator.requireLinkableContent(section.getRoadmap().getCourseCohortId(),
                    section.getCourseSectionId(), req.contentId(), section.getRoadmap().getSectionSource());
        }
        validator.requireLivesPolicyFits(null, req.type(), req.livesPolicyOrDefault());
        validator.requireRetriesFit(null, section.getRoadmap().getCourseCohortId(), req.allowedRetries());
        validator.requireDifficultyFits(null, section.getRoadmap().getCourseCohortId(), req.difficulty());
        validator.requireExamTimeLimit(null, req.type(), req.timeLimitMinutes());
        validator.requireIconFits(null, req.type(), req.iconKey());
        validator.requireResourceFits(null, req.type(), req.resourceUrl(), req.resourceType());
        validator.requireAvailabilityWindow(null, req.availableFrom(), req.availableUntil());
        roadmaps.findByIdForUpdate(section.getRoadmap().getId());
        shiftNodes(section, null, req.sortOrder());
        NodeEntity node = new NodeEntity();
        node.setSection(section);
        // available es solo la intención del profesor: nace encendido aunque el desafío siga en
        // borrador, y challenge_published (espejo del Motor) lo frena hasta que se publique. Va
        // acá y no en `apply`, que lo comparte la edición: el PUT no toca la disponibilidad.
        apply(node, req).setAvailable(req.availableOnCreate());
        if (req.contentId() != null) {
            node.setContentId(req.contentId());
        }
        validator.requireContentReady(node);
        mirrorChallengePublished(node, challenge);
        NodeEntity saved = nodes.save(node);
        if (req.hasInitialRules()) {
            updateRules(saved.getId(),
                    new RulesRequest(req.prerequisiteMode(), req.prerequisiteNodeIds(), req.rule()),
                    professorId);
        }
        requestRecovery(saved);
        inheritApprovals(saved, null);
        return toResponse(saved.toModel());
    }

    /**
     * Edita un nodo.
     * @param nodeId nodo
     * @param req datos nuevos
     * @return el nodo editado
     */
    @Transactional
    public NodeResponse updateNode(UUID nodeId, NodeRequest req) {
        return updateNode(nodeId, req, null);
    }

    /**
     * Edita un nodo y registra la edición en el log (HU-41, CA6, T-41.4).
     * Sin {@code lives_policy}, el nodo conserva la que tenía (HU-41 CA2, T-32.3).
     * Sacar de recuperación el último nodo de recuperación del roadmap responde
     * 409 ({@code roadmap.recovery-node-required}).
     * @param nodeId nodo
     * @param req datos nuevos
     * @param editedBy profesor que editó, o null sin autor
     * @return el nodo editado
     */
    @Transactional
    public NodeResponse updateNode(UUID nodeId, NodeRequest req, UUID editedBy) {
        NodeEntity node = editableNode(nodeId);
        boundaryGuard.requireEditable(node, req.type(), req.mandatory(), null);
        validator.requireAiRolesKnown(AiRolesRequest.of(req.aiRoles()));
        requireAiAvailableForRoles(node.getSection().getRoadmap().getCourseCohortId(),
                AiRolesRequest.of(req.aiRoles()), node.getAiRoles());
        validator.requireUniqueNodeName(node.getSection(), nodeId, req.name());
        Optional<MotorChallengeDetail> challenge = validator.requireKnownChallenge(nodeId, req.type(),
                req.challengeId(), editedBy, node.getSection().getRoadmap().getCourseCohortId());
        // Courses se consulta antes de bloquear: el lock no espera a un servicio remoto.
        validator.requireRetriesFit(nodeId, node.getSection().getRoadmap().getCourseCohortId(),
                req.allowedRetries());
        validator.requireDifficultyFits(nodeId, node.getSection().getRoadmap().getCourseCohortId(),
                req.difficulty());
        // La política vigente y toda la edición van bajo el lock del roadmap: la entidad cargada
        // antes puede estar desactualizada por una transacción que cambió la recuperación.
        LivesPolicy currentPolicy = lockNodeEdit(node);
        // El estado de partida es el vigente bajo el lock: se sincroniza la política de la base
        // para que el log no registre un cambio que hizo otra transacción, y recién después se
        // aplica la pedida, que es la que sí puede quedar registrada.
        node.setLivesPolicy(currentPolicy);
        Node before = node.toModel();
        LivesPolicy livesPolicy = req.livesPolicyOr(currentPolicy);
        RecoveryPolicyGuard.requireAllowed(recoveryProperties.systemManaged(), nodeId, currentPolicy,
                livesPolicy);
        node.setLivesPolicy(livesPolicy);
        validator.requireLivesPolicyFits(nodeId, req.type(), livesPolicy);
        validator.requireRecoveryNodeKeptOnUpdate(node.getSection().getRoadmap(), nodeId,
                currentPolicy, livesPolicy);
        ruleLeaves.requireRecoveryNodeHasNoDependents(nodeId, currentPolicy, livesPolicy);
        ruleLeaves.requireRecoveryNodeHasNoPrerequisites(nodeId, currentPolicy, livesPolicy);
        dropStaleRulesOfRecovery(node, currentPolicy, livesPolicy);
        validator.requireExamTimeLimit(nodeId, req.type(), req.timeLimitMinutes());
        validator.requireIconFits(nodeId, req.type(), req.iconKey());
        validator.requireResourceFits(nodeId, req.type(), cleared(req.resourceUrl()),
                cleared(req.resourceUrl()) != null ? req.resourceType() : null);
        validator.requireAvailabilityWindow(nodeId, req.availableFrom(), req.availableUntil());
        int position = boundaryGuard.positionFor(node, req.sortOrder());
        moveNode(node, position);
        apply(node, req).setSortOrder(position);
        node.setLivesPolicy(livesPolicy);
        validator.requireContentReady(node);
        mirrorChallengePublished(node, challenge);
        requestRecovery(node);
        Node after = node.toModel();
        editLog.recordEdit(nodeId, editedBy, NodeEditLogSupport.changedFields(before, after));
        inheritApprovals(node, before.getChallengeId());
        return toResponse(after);
    }

    /**
     * Edita parcialmente un nodo: null no toca el campo (T-01.1).
     * @param nodeId nodo
     * @param req cambios
     * @return el nodo editado
     */
    @Transactional
    public NodeResponse patchNode(UUID nodeId, NodePatch req) {
        return patchNode(nodeId, req, null);
    }

    /**
     * Edita parcialmente un nodo y registra la edición en el log (HU-41, CA6, T-41.4).
     * Ausente no toca el campo; los strings se vacían con cadena vacía, y vaciar
     * la URL limpia también su tipo. `difficulty` y posiciones solo por PUT.
     * Sacar de recuperación el último nodo de recuperación del roadmap responde
     * 409 ({@code roadmap.recovery-node-required}).
     * @param nodeId nodo
     * @param req cambios
     * @param editedBy profesor que editó, o null sin autor
     * @return el nodo editado
     */
    @Transactional
    @SuppressWarnings("PMD.CognitiveComplexity")
    public NodeResponse patchNode(UUID nodeId, NodePatch req, UUID editedBy) {
        NodeEntity node = editableNode(nodeId);
        boundaryGuard.requireEditable(node, req.type(), req.mandatory(), req.sortOrder());
        NodeType type = req.type() != null ? req.type() : node.getType();
        UUID challengeId = req.challengeId() != null ? req.challengeId() : node.getChallengeId();
        Optional<MotorChallengeDetail> challenge = Optional.empty();
        // Validaciones que no necesitan el lock y no tocan el nodo: el lock no espera a Courses.
        if (req.name() != null) {
            validator.requireUniqueNodeName(node.getSection(), nodeId, req.name());
        }
        if (req.type() != null || req.challengeId() != null) {
            challenge = validator.requireKnownChallenge(nodeId, type, challengeId, editedBy,
                    node.getSection().getRoadmap().getCourseCohortId());
        }
        AiRolesRequest aiRoles = AiRolesRequest.of(req.aiRoles());
        validator.requireAiRolesKnown(aiRoles);
        requireAiAvailableForRoles(node.getSection().getRoadmap().getCourseCohortId(), aiRoles, node.getAiRoles());
        validator.requireIconFits(nodeId, type, req.iconKey());
        validator.requireRetriesFit(nodeId, node.getSection().getRoadmap().getCourseCohortId(),
                req.allowedRetries());
        // A PATCH that does not touch the difficulty must not revalidate the saved one:
        // a custom key would fail while Courses is down even when editing the name.
        validator.requireDifficultyFits(nodeId, node.getSection().getRoadmap().getCourseCohortId(),
                req.difficulty());
        Integer timeLimit = req.timeLimitMinutes() != null ? req.timeLimitMinutes() : node.getTimeLimitMinutes();
        LivesPolicy currentPolicy = lockNodeEdit(node);
        // El estado de partida es el vigente bajo el lock: la política de la base se sincroniza
        // antes de la foto y la pedida se aplica después, así el log sólo registra el cambio real.
        node.setLivesPolicy(currentPolicy);
        Node before = node.toModel();
        LivesPolicy livesPolicy = req.livesPolicyOr(currentPolicy);
        RecoveryPolicyGuard.requireAllowed(recoveryProperties.systemManaged(), nodeId, currentPolicy,
                livesPolicy);
        node.setLivesPolicy(livesPolicy);
        validator.requireLivesPolicyFits(nodeId, type, livesPolicy);
        validator.requireRecoveryNodeKeptOnUpdate(node.getSection().getRoadmap(), nodeId,
                currentPolicy, livesPolicy);
        ruleLeaves.requireRecoveryNodeHasNoDependents(nodeId, currentPolicy, livesPolicy);
        ruleLeaves.requireRecoveryNodeHasNoPrerequisites(nodeId, currentPolicy, livesPolicy);
        dropStaleRulesOfRecovery(node, currentPolicy, livesPolicy);
        validator.requireExamTimeLimit(nodeId, type, timeLimit);

        if (req.name() != null) {
            node.setName(req.name());
        }
        // El tipo resultante suelta el material, el recurso y el icono que no le corresponden
        // antes de validar el recurso: un nodo que deja de ser lectura no puede conservarlo.
        if (req.type() != null) {
            node.setType(req.type());
            dropContentUnlessContent(node);
            dropResourceUnlessContent(node);
            dropIconUnlessAccepted(node);
        }
        String resourceUrl = req.resourceUrl() != null ? cleared(req.resourceUrl()) : node.getResourceUrl();
        ResourceType resourceType = resolvedResourceType(req, node, resourceUrl);
        validator.requireResourceFits(nodeId, type, resourceUrl, resourceType);
        if (req.challengeId() != null) {
            replaceChallenge(node, req.challengeId());
        }
        if (req.mandatory() != null) {
            node.setMandatory(req.mandatory());
        }
        if (req.allowedRetries() != null) {
            node.setAllowedRetries(req.allowedRetries());
        }
        if (req.timeLimitMinutes() != null) {
            node.setTimeLimitMinutes(req.timeLimitMinutes());
        }
        if (req.iconKey() != null) {
            node.setIconKey(req.iconKey());
        }
        if (aiRoles.present()) {
            // null = vuelve a heredar los del desafío; [] = no habilita ninguno. Faltar conserva
            // la selección guardada, así un cliente que no conoce el campo no la borra (#375).
            node.setAiRoles(AiRoles.fromRequest(aiRoles.roles()));
        }
        applyEditorFields(node, req, resourceUrl, resourceType);
        if (req.sortOrder() != null) {
            // El roadmap ya quedó bloqueado al empezar la edición: moveNode corre serializado.
            moveNode(node, req.sortOrder());
        }
        validator.requireContentReady(node);
        mirrorChallengePublished(node, challenge);
        requestRecovery(node);
        Node after = node.toModel();
        editLog.recordEdit(nodeId, editedBy, NodeEditLogSupport.changedFields(before, after));
        inheritApprovals(node, before.getChallengeId());
        return toResponse(after);
    }

    /**
     * Copia al nodo el estado del desafío en el Motor ({@code challenge_published}). Sin desafío
     * el nodo queda publicado; si el Motor no dio el detalle (camino interno) se conserva el
     * valor, que {@code replaceChallenge} ya dejó en true al cambiar el desafío.
     * @param node nodo ya editado
     * @param challenge detalle del desafío resultante; vacío si no se validó
     */
    private static void mirrorChallengePublished(NodeEntity node, Optional<MotorChallengeDetail> challenge) {
        if (node.getChallengeId() == null) {
            node.setChallengePublished(true);
            return;
        }
        challenge.ifPresent(detail -> node.setChallengePublished(detail.isPublished()));
    }

    /**
     * Marca un nodo disponible o no (T-01.4, flag manual del profesor).
     * @param nodeId nodo
     * @param available visible pero no iniciable cuando es false
     * @return el nodo actualizado
     */
    @Transactional
    public NodeResponse updateAvailability(UUID nodeId, boolean available) {
        return updateAvailability(nodeId, available, null);
    }

    /**
     * Marca un nodo disponible o no y lo registra en el log (T-41.4).
     * @param nodeId nodo
     * @param available visible pero no iniciable cuando es false
     * @param editedBy profesor que editó, o null sin autor
     * @return el nodo actualizado
     */
    @Transactional
    public NodeResponse updateAvailability(UUID nodeId, boolean available, UUID editedBy) {
        NodeEntity node = editableNode(nodeId);
        // available es solo la intención del profesor: se puede encender un desafío en borrador y
        // el nodo abre cuando el desafío se publica (challenge_published).
        boolean changed = node.isAvailable() != available;
        if (!available && changed) {
            // Apagar la última recuperación iniciable deja al alumno sin salida: la regla se
            // decide con el lock del roadmap y con la política vigente de la base, igual que
            // una edición o una baja.
            LivesPolicy currentPolicy = lockNodeEdit(node);
            validator.requireRecoveryNodeKeptOnDisable(node.getSection().getRoadmap(), nodeId,
                    currentPolicy);
        }
        node.setAvailable(available);
        validator.requireContentReady(node);
        requestRecovery(node);
        editLog.recordEdit(nodeId, editedBy, changed ? List.of("available") : List.of());
        return toResponse(node.toModel());
    }

    /**
     * Guarda los efectos de ítem permitidos en el intento (HU-65, T-41.2).
     * Solo el catálogo de Motor; la lista vacía significa "ninguno" y se
     * distingue de {@code null}, que deja decidir al Motor.
     * @param nodeId nodo
     * @param effects códigos pedidos; vacío = ninguno
     * @param editedBy profesor que editó, o null sin autor
     * @return el nodo actualizado
     */
    @Transactional
    public NodeResponse updateItemEffects(UUID nodeId, List<String> effects, UUID editedBy) {
        NodeEntity node = editableNode(nodeId);
        String stored = ItemEffects.fromRequest(effects);
        // Un examen no lleva ítems: la regla es de negocio, no solo de la pantalla.
        if (node.getType() == NodeType.EXAM && stored != null && !stored.isBlank()) {
            throw new ApiException(HttpStatus.CONFLICT, "node.exam-no-items", nodeId);
        }
        boolean changed = !Objects.equals(node.getAllowedItemEffects(), stored);
        node.setAllowedItemEffects(stored);
        node.setItemEffectsDecided(stored != null);
        editLog.recordEdit(nodeId, editedBy, changed ? List.of("allowedItemEffects") : List.of());
        return toResponse(node.toModel());
    }

    /**
     * Marca si el nodo se apoya en IA y lo registra en el log (T-41.4).
     * El inicio y el fin de la unidad no son desafíos: no llevan la marca.
     * @param nodeId nodo
     * @param request marca de IA, modo y nivel pedidos; se validan contra el estado actual del nodo
     * @param editedBy profesor que editó, o null sin autor
     * @return el nodo actualizado
     */
    @Transactional
    public NodeResponse updateAiSettings(UUID nodeId, UsesAiRequest request, UUID editedBy) {
        NodeEntity node = editableNode(nodeId);
        boundaryGuard.requireAiFlagEditable(node);
        nodeAiLock.requireUnlocked(nodeId);
        AiSettings settings = request.settings(node.getAiMode(), node.getAgentLevel());
        // Apagar o heredar nunca se rechaza; encender o fijar modo exige IA habilitada en Courses.
        boolean turnsOn = Boolean.TRUE.equals(settings.usesAi()) && !Boolean.TRUE.equals(node.getUsesAi());
        boolean setsMode = settings.aiMode() != null && settings.aiMode() != node.getAiMode();
        if (turnsOn || setsMode) {
            requireAiEnabled(node.getSection().getRoadmap().getCourseCohortId());
        }
        List<String> changed = new ArrayList<>();
        if (!Objects.equals(node.getUsesAi(), settings.usesAi())) {
            changed.add("usesAi");
        }
        if (node.getAiMode() != settings.aiMode()) {
            changed.add("aiMode");
        }
        if (node.getAgentLevel() != settings.agentLevel()) {
            changed.add("agentLevel");
        }
        node.setUsesAi(settings.usesAi());
        node.setAiMode(settings.aiMode());
        node.setAgentLevel(settings.agentLevel());
        editLog.recordEdit(nodeId, editedBy, changed);
        return toResponse(node.toModel());
    }

    /**
     * Fija asistentes de IA solo si Courses habilitó la IA de la cohorte; con la lista sin
     * cambios, vacía o heredada no consulta nada.
     * @param courseCohortId cohorte del nodo
     * @param roles asistentes pedidos
     * @param stored asistentes guardados
     */
    private void requireAiAvailableForRoles(UUID courseCohortId, AiRolesRequest roles, String stored) {
        if (roles.present() && roles.roles() != null && !roles.roles().isEmpty()
                && !Objects.equals(AiRoles.fromRequest(roles.roles()), stored)) {
            requireAiEnabled(courseCohortId);
        }
    }

    /**
     * Escritura con IA: falla cerrado, si Courses no responde la excepción es 503
     * {@code courses.ai-policy-unavailable}.
     * @param courseCohortId cohorte del nodo
     * @throws ApiException 409 {@code node.ai-not-available} si la cohorte no tiene IA habilitada
     */
    private void requireAiEnabled(UUID courseCohortId) {
        if (!courseAiPolicy.isAiEnabled(courseCohortId)) {
            throw new ApiException(HttpStatus.CONFLICT, "node.ai-not-available", courseCohortId);
        }
    }

    /**
     * Permiso efectivo de IA del nodo para el flujo de autoría (#332).
     * La cohorte lo habilita en Courses y el nodo debe estar marcado.
     * @param courseCohortId cohorte de la ruta
     * @param nodeId nodo consultado
     * @return true solo si ambos permisos están vigentes
     */
    @Transactional(readOnly = true)
    public boolean aiAllowed(UUID courseCohortId, UUID nodeId) {
        return aiPolicy(courseCohortId, nodeId).aiAllowed();
    }

    /**
     * Permiso efectivo de IA del nodo y los asistentes que pide, para el flujo de autoría.
     * @param courseCohortId cohorte de la ruta
     * @param nodeId nodo consultado
     * @return el permiso, y los asistentes ({@code null} = hereda)
     */
    @Transactional(readOnly = true)
    public NodeAiPolicy aiPolicy(UUID courseCohortId, UUID nodeId) {
        NodeEntity node = nodes.findById(nodeId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, NODE_NOT_FOUND, nodeId));
        if (!node.getSection().getRoadmap().getCourseCohortId().equals(courseCohortId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, NODE_NOT_FOUND, nodeId);
        }
        List<String> roles = AiRoles.toWire(node.getAiRoles());
        // Solo un desafío (o un examen) puede reclamar la IA; una unidad, un borde o una
        // lectura no tienen nada que corregir.
        if (!node.getType().isChallenge() && node.getType() != NodeType.EXAM) {
            return new NodeAiPolicy(false, AiPolicy.NONE, roles);
        }
        // Un nodo que no fija la marca la hereda del desafío: la cohorte decide sola.
        boolean allowed = !Boolean.FALSE.equals(node.getUsesAi()) && courseAiPolicy.isAiEnabled(courseCohortId);
        return new NodeAiPolicy(allowed,
                AiPolicy.resolve(node.getUsesAi(), node.getAiMode(), node.getAgentLevel(), allowed), roles);
    }

    /**
     * Marca como «desafío no disponible» los nodos del desafío que el Motor dio de baja
     * (T-32.1, HU-01 CA8): los apaga como el PATCH manual de disponibilidad, sin tocar
     * el progreso. Idempotente: los ya marcados no se tocan, así que el evento repetido
     * no cambia nada ni deja otra entrada en el log.
     * @param challengeId desafío archivado en el Motor
     * @param archivedBy quién lo archivó, o null si el Motor no lo informa
     * @return cantidad de nodos marcados en esta llamada
     */
    @Transactional
    public int markChallengeUnavailable(UUID challengeId, UUID archivedBy) {
        List<NodeEntity> affected = nodes.findByChallengeIdAndChallengeUnavailableFalse(challengeId).stream()
                // Un curso archivado es inmutable: el evento no cambia sus estadisticas.
                .filter(node -> !node.getSection().getRoadmap().isArchived())
                .toList();
        for (NodeEntity node : affected) {
            List<String> changed = node.isAvailable()
                    ? List.of("available", "challengeUnavailable")
                    : List.of("challengeUnavailable");
            node.setAvailable(false);
            node.setChallengeUnavailable(true);
            editLog.recordEdit(node.getId(), archivedBy, changed);
        }
        return affected.size();
    }

    /**
     * Un nodo que recibe un desafío hereda sus aprobados en el roadmap (#471).
     * @param node nodo creado o editado
     * @param previousChallengeId desafío que tenía; null en el alta
     */
    private void inheritApprovals(NodeEntity node, UUID previousChallengeId) {
        if (!Objects.equals(previousChallengeId, node.getChallengeId())) {
            RoadmapEntity roadmap = node.getSection().getRoadmap();
            challengeApprovals.inherit(roadmap.getCourseCohortId(), roadmap.getId(), node.getId(),
                    node.getChallengeId());
        }
    }

    /**
     * Cambia el desafío del nodo, por PATCH o por PUT. Otro desafío (o ninguno) borra
     * la marca de baja del anterior; la disponibilidad la vuelve a encender el profesor.
     * @param node nodo editado
     * @param challengeId desafío nuevo; null si el nodo queda sin desafío
     */
    private static void replaceChallenge(NodeEntity node, UUID challengeId) {
        if (!Objects.equals(challengeId, node.getChallengeId())) {
            node.setChallengeUnavailable(false);
            // El estado del nuevo desafío lo copia mirrorChallengePublished del detalle del Motor.
            node.setChallengePublished(true);
            node.setChallengePublishedCheckedAt(null);
        }
        node.setChallengeId(challengeId);
    }

    /**
     * Agrega una arista de prerrequisito (HU-01, T-01.3).
     * @param nodeId nodo que exige el prerrequisito
     * @param prerequisiteNodeId prerrequisito
     * @return la arista creada o restaurada
     */
    @Transactional
    public PrerequisiteResponse addPrerequisite(UUID nodeId, UUID prerequisiteNodeId) {
        boundaryGuard.requireNoBoundary(nodeId, List.of(prerequisiteNodeId));
        validator.requirePrerequisitesInScope(nodeId, List.of(prerequisiteNodeId));
        PrerequisiteResponse added = editor.addPrerequisite(nodeId, prerequisiteNodeId);
        // Si el nodo ya tiene un árbol, el gate lee el árbol y no la arista plana: la hoja se suma a la raíz.
        unlockRules.appendToRoot(nodeId, RuleOwnerType.NODE, cohortOfNode(nodeId), prerequisiteNodeId);
        return added;
    }


    /**
     * Baja lógica de un nodo.
     * La baja deja el hueco de posición: no se renumera (T-01.2). Las aristas
     * planas que lo exigían se dan de baja con él; las hojas de reglas guardadas
     * quedan, para no perder los desbloqueos ya alcanzados (DEC-005).
     * Cualquier nodo de recuperación se puede borrar, también el último: la
     * sección no lo vuelve a crear sola y se cancela su job activo. Sacarlo de
     * recuperación, apagarlo o borrar su sección sigue siendo 409.
     * @param nodeId nodo
     */
    @Transactional
    public void deleteNode(UUID nodeId) {
        NodeEntity node = editableNode(nodeId);
        RoadmapEntity roadmap = node.getSection().getRoadmap();
        // Mismo orden que publicar la recuperación: primero el job de la sección, después el
        // roadmap. Al revés, un borrado y una publicación concurrentes se bloquean entre sí.
        UUID sectionId = node.getSection().getId();
        Optional<UUID> activeJob = node.getLivesPolicy() == LivesPolicy.RECOVERY
                ? recoveryJobs.lockActiveJobOfSection(sectionId) : Optional.empty();
        // El lock del roadmap: la baja también compite con ediciones que sacan nodos de recuperación.
        roadmaps.findByIdForUpdate(roadmap.getId());
        editor.giveUpTouching(List.of(nodeId));
        structureValidator.requireNoNodeLosesItsPath(roadmap, List.of(nodeId));
        node.softDelete();
        // La baja retira el aprobado del desafio; el XP y las insignias son recompensas y quedan.
        completedNodes.softDeleteByNodeIds(List.of(nodeId));
        retireBadgesOf(List.of(nodeId));
        // Un job en curso no puede volver a crear el nodo borrado; si queda otra recuperación en la
        // sección el job sigue y publica sobre esa.
        if (activeJob.isPresent() && nodes.countRecoveryNodesInSection(sectionId) == 0) {
            recoveryJobs.cancel(activeJob.get());
        }
    }

    /**
     * Da de baja las insignias que se ganan con esos nodos: ya no se pueden
     * ganar. Lo ya ganado se conserva (DEC-005).
     * @param nodeIds nodos dados de baja
     */
    private void retireBadgesOf(Collection<UUID> nodeIds) {
        if (!nodeIds.isEmpty()) {
            badges.findByNodeIdIn(nodeIds).forEach(BadgeEntity::softDelete);
        }
    }

    /**
     * Serializa una edición de nodo y devuelve su política vigente ya con el lock tomado.
     * Toda edición bloquea el roadmap: la política de recuperación se decide y se escribe bajo el
     * mismo lock, y `moveNode` no compite con otras ediciones de la unidad. La entidad cargada
     * antes del lock no sirve para decidir: otra transacción pudo cambiar la política mientras
     * esperaba, y Hibernate no la refresca al bloquear el roadmap.
     * @param node nodo con su estado previo (sólo para el roadmap y el id)
     * @return política vigente leída de la base con el lock tomado
     * @throws ApiException 404 si el nodo se dio de baja mientras esperaba el lock
     */
    private LivesPolicy lockNodeEdit(NodeEntity node) {
        roadmaps.findByIdForUpdate(node.getSection().getRoadmap().getId());
        LivesPolicy current = nodes.livesPolicyOf(node.getId());
        // La entidad cargada antes del lock puede estar ya dada de baja: la lectura de la
        // política vigente no la ve y devuelve null, así que seguía con una entidad muerta
        // hasta romper el NOT NULL de lives_policy (500). Se responde igual que en el resto
        // del servicio para el nodo que ya no está.
        if (current == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, NODE_NOT_FOUND, node.getId());
        }
        return current;
    }

    /**
     * Mueve un nodo al final de otra unidad del mismo roadmap (HU-01, T-01.2).
     * Rechaza la unidad de otro roadmap (400), el nombre ya usado en la unidad
     * destino (409), el material vinculado que no es de esa unidad (404/409) y
     * el movimiento que rompe el orden estricto del grafo (409). Registra la
     * edición en el log (T-41.4).
     * @param nodeId nodo que se mueve
     * @param sectionId unidad destino
     * @param editedBy profesor que editó, o null sin autor
     * @return el nodo actualizado, ya en la unidad destino
     */
    @Transactional
    public NodeResponse moveNode(UUID nodeId, UUID sectionId, UUID editedBy) {
        NodeEntity node = editableNode(nodeId);
        boundaryGuard.requireMovable(node);
        SectionEntity destination = editableSection(sectionId);
        UUID roadmapId = node.getSection().getRoadmap().getId();
        if (!destination.getRoadmap().getId().equals(roadmapId)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "node.section-invalid", sectionId, nodeId);
        }
        validator.requireUniqueNodeName(destination, nodeId, node.getName());
        validator.requireMovableContent(destination, node);
        roadmaps.findByIdForUpdate(roadmapId);
        int position = endPosition(destination);
        boolean changesSection = !node.getSection().getId().equals(destination.getId());
        boolean changesOrder = node.getSortOrder() != position;
        node.setSection(destination);
        node.setSortOrder(position);
        List<String> changed = new ArrayList<>();
        if (changesSection) {
            changed.add("sectionId");
        }
        if (changesOrder) {
            changed.add("sortOrder");
        }
        editLog.recordEdit(nodeId, editedBy, changed);
        return toResponse(node.toModel());
    }

    /**
     * Posición de un nodo al final de la unidad: una más que la última usada
     * (T-01.2). El inicio y el fin quedan fuera del rango (sort_order 0).
     * @param section unidad destino
     * @return la posición libre al final
     */
    private static int endPosition(SectionEntity section) {
        return section.getNodes().stream().mapToInt(NodeEntity::getSortOrder).max().orElse(0) + 1;
    }

    /**
     * Cohorte de una sección, para validar el dueño antes de escribir (T-01.4).
     * @param sectionId sección
     * @return la cohorte
     */
    @Transactional(readOnly = true)
    public UUID cohortOfSection(UUID sectionId) {
        return sections.findById(sectionId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "section.not-found", sectionId))
                .getRoadmap().getCourseCohortId();
    }

    /**
     * Cohorte de un nodo, para validar el dueño antes de escribir (T-01.4).
     * @param nodeId nodo
     * @return la cohorte
     */
    @Transactional(readOnly = true)
    public UUID cohortOfNode(UUID nodeId) {
        return nodes.findById(nodeId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, NODE_NOT_FOUND, nodeId))
                .getSection().getRoadmap().getCourseCohortId();
    }

    /**
     * Marca o desmarca un nodo de contenido como lectura obligatoria (HU-11, T-11.1).
     * Solo nodos CONTENIDO (los demás usan {@code mandatory} para otra cosa).
     * No toca lo completado: rige hacia adelante (RF-CFG-06), el gate lo lee en vivo.
     * @param nodeId nodo de contenido
     * @param mandatory obligatorio nuevo
     * @return el estado efectivo, el mismo que ve el próximo gate
     */
    @Transactional
    public MandatoryResponse updateMandatory(UUID nodeId, boolean mandatory) {
        return updateMandatory(nodeId, mandatory, null);
    }

    /**
     * Marca o desmarca un contenido como lectura obligatoria y lo registra (T-41.4).
     * Solo CONTENIDO. No toca lo completado: rige hacia adelante (RF-CFG-06).
     * @param nodeId nodo de contenido
     * @param mandatory obligatorio nuevo
     * @param editedBy profesor que editó, o null sin autor
     * @return el estado efectivo, el mismo que ve el próximo gate
     */
    @Transactional
    public MandatoryResponse updateMandatory(UUID nodeId, boolean mandatory, UUID editedBy) {
        NodeEntity node = editableNode(nodeId);
        if (node.getType() != NodeType.CONTENT) {
            throw new ApiException(HttpStatus.CONFLICT, "node.not-content", nodeId);
        }
        boolean changed = node.isMandatory() != mandatory;
        node.setMandatory(mandatory);
        editLog.recordEdit(nodeId, editedBy, changed ? List.of("mandatory") : List.of());
        return new MandatoryResponse(node.getId(), node.getSection().getId(), node.isMandatory());
    }

    /**
     * Vincula un nodo de contenido a un material de Courses, o lo desvincula
     * con null (HU-04, T-04.1). Solo nodos CONTENIDO; el material tiene que
     * estar publicado en la sección de la unidad. No toca las lecturas.
     * @param nodeId nodo de contenido
     * @param contentId material de Courses, o null para desvincular
     * @return el nodo actualizado
     */
    @Transactional
    public NodeResponse updateContent(UUID nodeId, UUID contentId) {
        NodeEntity node = editableNode(nodeId);
        if (node.getType() != NodeType.CONTENT) {
            throw new ApiException(HttpStatus.CONFLICT, "node.not-content", nodeId);
        }
        if (contentId != null) {
            SectionEntity unit = node.getSection();
            validator.requireLinkableContent(unit.getRoadmap().getCourseCohortId(), unit.getCourseSectionId(),
                    contentId, unit.getRoadmap().getSectionSource());
        }
        node.setContentId(contentId);
        if (!node.hasMaterial()) {
            // Desvincular deja el nodo sin material: no puede seguir iniciable.
            node.setAvailable(false);
        }
        return toResponse(node.toModel());
    }

    /**
     * Pide evaluar la recuperación de la sección cuando el desafío quedó
     * iniciable. El listener corre después del commit y no revierte el nodo.
     * @param node nodo recién guardado o editado
     */
    private void requestRecovery(NodeEntity node) {
        if (!RecoveryStartability.isStartable(node)) {
            return;
        }
        RecoveryModality modality = RecoveryModality.of(node.getType());
        SectionEntity section = node.getSection();
        recoveryEvents.request(section.getRoadmap().getCourseCohortId(), section.getRoadmap().getId(),
                section.getId(), node.getId(), node.getChallengeId(), modality);
    }

    /**
     * Vuelve a crear el inicio y el fin que el profesor borró de una unidad
     * (HU-64): nacen con su nombre por defecto y sin texto. Lo que la unidad
     * ya tiene no se toca.
     * @param sectionId unidad
     * @return los nodos creados; vacía si no le faltaba ninguno
     * @throws ApiException 400 {@code section.boundaries-subsection} si es una subsección,
     *         que usa el inicio y el fin de su unidad
     */
    @Transactional
    public List<NodeResponse> restoreBoundaries(UUID sectionId) {
        SectionEntity section = editableSection(sectionId);
        if (section.isSubsection()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "section.boundaries-subsection", sectionId);
        }
        // El lock evita que dos restauraciones a la vez creen dos inicios.
        roadmaps.findByIdForUpdate(section.getRoadmap().getId());
        return boundaryNodes.addTo(section).stream()
                .map(node -> toResponse(node.toModel()))
                .toList();
    }

    private SectionEntity editableSection(UUID sectionId) {
        SectionEntity section = sections.findById(sectionId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "section.not-found", sectionId));
        validateEditable(section.getRoadmap());
        return section;
    }

    private NodeEntity editableNode(UUID nodeId) {
        NodeEntity node = nodes.findById(nodeId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, NODE_NOT_FOUND, nodeId));
        validateEditable(node.getSection().getRoadmap());
        return node;
    }

    private static void validateEditable(RoadmapEntity roadmap) {
        if (roadmap.isArchived()) {
            throw new ApiException(HttpStatus.CONFLICT, "course.archived", roadmap.getCourseCohortId());
        }
    }

    private SectionEntity apply(SectionEntity section, SectionRequest req) {
        section.setName(req.name());
        section.setSortOrder(req.sortOrder());
        section.setBiome(req.biome());
        section.setAvailableFrom(req.availableFrom());
        section.setAvailableUntil(req.availableUntil());
        return section;
    }

    private static NodeEntity apply(NodeEntity node, NodeRequest req) {
        node.setType(req.type());
        node.setName(req.name());
        node.setSortOrder(req.sortOrder());
        replaceChallenge(node, req.challengeId());
        node.setMandatory(req.mandatory());
        node.setLivesPolicy(req.livesPolicyOrDefault());
        node.setIconKey(req.iconKey());
        node.setDescription(cleared(req.description()));
        node.setDifficulty(DifficultyKey.normalize(req.difficulty()));
        String resourceUrl = cleared(req.resourceUrl());
        node.setResourceUrl(resourceUrl);
        node.setResourceType(resourceUrl != null ? req.resourceType() : null);
        node.setPositionX(req.positionX());
        node.setPositionY(req.positionY());
        node.setBiome(cleared(req.biome()));
        node.setAvailableFrom(req.availableFrom());
        node.setAvailableUntil(req.availableUntil());
        node.setAllowedRetries(req.allowedRetries());
        node.setTimeLimitMinutes(req.timeLimitMinutes());
        // null = sin override (hereda los del desafío); [] = ninguno. El catálogo se valida en
        // `GraphValidator.requireAiRolesKnown`, antes de consultar servicios remotos. Si el campo
        // no vino, el nodo conserva los asistentes que ya tenía (#375).
        AiRolesRequest aiRoles = AiRolesRequest.of(req.aiRoles());
        if (aiRoles.present()) {
            node.setAiRoles(AiRoles.fromRequest(aiRoles.roles()));
        }
        dropContentUnlessContent(node);
        return node;
    }

    /**
     * Aplica los campos del editor en un patch: null no toca el campo (T-41.2).
     * @param node entidad a modificar
     * @param req cambios
     * @param resourceUrl URL ya normalizada (blanco = borrar)
     * @param resourceType tipo ya resuelto (null si se borró la URL)
     */
    private static void applyEditorFields(NodeEntity node, NodePatch req, String resourceUrl,
                                          ResourceType resourceType) {
        if (req.description() != null) {
            node.setDescription(cleared(req.description()));
        }
        if (req.difficulty() != null) {
            node.setDifficulty(DifficultyKey.normalize(req.difficulty()));
        }
        if (req.resourceUrl() != null || req.resourceType() != null) {
            node.setResourceUrl(resourceUrl);
            node.setResourceType(resourceType);
        }
        if (req.positionX() != null) {
            node.setPositionX(req.positionX());
        }
        if (req.positionY() != null) {
            node.setPositionY(req.positionY());
        }
        if (req.biome() != null) {
            node.setBiome(cleared(req.biome()));
        }
    }

    /**
     * Vacío como "borrar" (T-41.2): en PATCH null no toca el campo, así que
     * una cadena en blanco es la forma de vaciar descripción, URL o bioma.
     * @param value valor pedido, posiblemente nulo o en blanco
     * @return null si vino en blanco, el valor si no
     */
    private static String cleared(String value) {
        return value != null && value.isBlank() ? null : value;
    }

    /**
     * Tipo resultante del material: sin URL no hay tipo (T-41.2).
     * @param req cambios
     * @param node estado vigente
     * @param resourceUrl URL ya normalizada (blanco = borrar)
     * @return el tipo pedido o vigente, o null si se borró la URL
     */
    private static ResourceType resolvedResourceType(NodePatch req, NodeEntity node, String resourceUrl) {
        if (resourceUrl == null) {
            return null;
        }
        return req.resourceType() != null ? req.resourceType() : node.getResourceType();
    }

    /**
     * Un nodo que deja de ser CONTENIDO pierde su material vinculado (HU-04).
     * @param node nodo con el tipo ya aplicado
     */
    private static void dropContentUnlessContent(NodeEntity node) {
        if (node.getType() != NodeType.CONTENT) {
            node.setContentId(null);
        }
    }

    /**
     * Un nodo que deja de ser CONTENIDO pierde el material externo (T-41.2).
     * @param node nodo con el tipo ya aplicado
     */
    private static void dropResourceUnlessContent(NodeEntity node) {
        if (node.getType() != NodeType.CONTENT) {
            node.setResourceUrl(null);
            node.setResourceType(null);
        }
    }

    /**
     * Un nodo que deja de ser desafío o examen pierde el ícono (HU-43, T-32.5).
     * @param node nodo con el tipo ya aplicado
     */
    private static void dropIconUnlessAccepted(NodeEntity node) {
        if (!node.getType().acceptsIcon()) {
            node.setIconKey(null);
        }
    }

    /**
     * Desplaza las hermanas desde la posición pedida (T-01.2).
     * Corre en la transacción del llamante, ya serializada por cohorte.
     * @param section sección con su roadmap y su padre ya puestos
     * @param ignoreId sección a no mover, o null en el alta
     * @param from posición pedida
     */
    private void shiftSections(SectionEntity section, UUID ignoreId, int from) {
        siblingsOf(section).stream()
                .filter(sibling -> !sibling.getId().equals(ignoreId) && sibling.getSortOrder() >= from)
                .forEach(sibling -> sibling.setSortOrder(sibling.getSortOrder() + 1));
    }

    /**
     * Unidades que comparten padre con la indicada: las raíces del roadmap, o
     * las zonas de la misma unidad (T-58.2). Incluye a la propia si ya existe.
     * @param section sección con su roadmap y su padre ya puestos
     * @return las hermanas en orden de posición
     */
    private List<SectionEntity> siblingsOf(SectionEntity section) {
        UUID parentId = section.parentSectionId();
        return sections.findByRoadmapOrderBySortOrderAsc(section.getRoadmap()).stream()
                .filter(candidate -> Objects.equals(parentId, candidate.parentSectionId()))
                .toList();
    }

    /**
     * Mueve una sección a su nueva posición entre sus hermanas (T-01.2).
     * @param section sección a mover
     * @param to posición pedida
     */
    private void moveSection(SectionEntity section, int to) {
        int from = section.getSortOrder();
        if (to == from) {
            return;
        }
        siblingsOf(section).stream()
                .filter(sibling -> !sibling.getId().equals(section.getId()))
                .filter(sibling -> to > from
                        ? sibling.getSortOrder() > from && sibling.getSortOrder() <= to
                        : sibling.getSortOrder() >= to && sibling.getSortOrder() < from)
                .forEach(sibling -> sibling.setSortOrder(sibling.getSortOrder() + (to > from ? -1 : 1)));
        section.setSortOrder(to);
    }

    /**
     * Desplaza los nodos desde la posición pedida (T-01.2).
     * @param section sección
     * @param ignoreId nodo a no mover, o null en el alta
     * @param from posición pedida
     */
    private void shiftNodes(SectionEntity section, UUID ignoreId, int from) {
        nodes.findBySectionOrderBySortOrderAsc(section).stream()
                .filter(node -> !node.getId().equals(ignoreId) && node.getSortOrder() >= from)
                .forEach(node -> node.setSortOrder(node.getSortOrder() + 1));
    }

    /**
     * Mueve un nodo a su nueva posición, desplazando el rango (T-01.2).
     * @param node nodo a mover
     * @param to posición pedida
     */
    private void moveNode(NodeEntity node, int to) {
        int from = node.getSortOrder();
        if (to == from) {
            return;
        }
        nodes.findBySectionOrderBySortOrderAsc(node.getSection()).stream()
                .filter(sibling -> !sibling.getId().equals(node.getId()))
                .filter(sibling -> to > from
                        ? sibling.getSortOrder() > from && sibling.getSortOrder() <= to
                        : sibling.getSortOrder() >= to && sibling.getSortOrder() < from)
                .forEach(sibling -> sibling.setSortOrder(sibling.getSortOrder() + (to > from ? -1 : 1)));
        node.setSortOrder(to);
    }

    /**
     * Guarda modo y prerrequisitos del nodo (HU-13, T-13.1).
     * Valida antes de escribir (400 si no existe, 409 si cierra un ciclo)
     * y serializa las ediciones del roadmap para evitar ciclos simultáneos.
     * @param nodeId nodo que exige los prerrequisitos
     * @param req modo y prerrequisitos
     * @return la regla efectiva
     */
    @Transactional
    public RulesResponse updateRules(UUID nodeId, RulesRequest req) {
        return updateRules(nodeId, req, null);
    }

    /**
     * Guarda modo y prerrequisitos y registra la edición (T-41.4).
     * Valida antes de escribir (400 si no existe, 409 si cierra un ciclo).
     * @param nodeId nodo que exige los prerrequisitos
     * @param req modo y prerrequisitos
     * @param editedBy profesor que editó, o null sin autor
     * @return la regla efectiva
     */
    @Transactional
    public RulesResponse updateRules(UUID nodeId, RulesRequest req, UUID editedBy) {
        NodeEntity node = editableNode(nodeId);
        boundaryGuard.requireNoBoundary(nodeId, BoundaryNodeGuard.elementsOf(req));
        UUID roadmapId = node.getSection().getRoadmap().getId();
        roadmaps.findByIdForUpdate(roadmapId);
        RuleGroup tree = unlockRules.fromRequest(req.mode(), req.prerequisiteNodeIds(), req.rule());
        if (tree.isEmpty()) {
            return clearNodeRules(node, req.mode(), editedBy);
        }
        unlockRules.requireSavable(tree);
        ruleLeaves.requireEligibleForNode(node, tree);
        // Solo las hojas de nodo caben en las aristas planas: las de sección viven en el árbol.
        Set<UUID> wanted = new LinkedHashSet<>(tree.leavesOf(RuleElementType.NODE, RuleElementType.NODE));
        wanted.forEach(prerequisiteId -> editor.requireInRoadmap(nodeId, prerequisiteId, roadmapId));
        validator.requirePrerequisitesInScope(nodeId, wanted);
        dependencies.assertNoCycle(RuleOwnerType.NODE, nodeId, tree, "node.prerequisite-cycle");
        PrerequisiteMode currentMode = node.getPrerequisiteMode();
        List<UUID> currentIds = reader.prerequisitesOf(nodeId);
        RuleGroup currentRule = unlockRules.nodeRule(nodeId, currentMode);
        node.setPrerequisiteMode(tree.op());
        editor.replacePrerequisites(nodeId, wanted);
        unlockRules.save(nodeId, RuleOwnerType.NODE, node.getSection().getRoadmap().getCourseCohortId(), tree);
        List<String> changed = new ArrayList<>();
        if (currentMode != tree.op()) {
            changed.add("prerequisiteMode");
        }
        if (!currentIds.equals(List.copyOf(wanted))) {
            changed.add("prerequisiteNodeIds");
        }
        if ((unlockRules.isStructured(tree, RuleElementType.NODE)
                || unlockRules.isStructured(currentRule, RuleElementType.NODE)) && !tree.equals(currentRule)) {
            changed.add("unlockRule");
        }
        editLog.recordEdit(nodeId, editedBy, changed);
        return new RulesResponse(nodeId, tree.op(), List.copyOf(wanted), unlockRules.toDto(tree));
    }

    /**
     * Al pasar a recuperación, da de baja el árbol que quedó solo con hojas
     * caídas: si esos elementos volvieran desde Courses, no tienen que volver a
     * trabar a la recuperación.
     * @param node nodo editado
     * @param current política vigente
     * @param requested política pedida
     */
    private void dropStaleRulesOfRecovery(NodeEntity node, LivesPolicy current, LivesPolicy requested) {
        if (current == LivesPolicy.RECOVERY || requested != LivesPolicy.RECOVERY) {
            return;
        }
        unlockRules.save(node.getId(), RuleOwnerType.NODE, node.getSection().getRoadmap().getCourseCohortId(),
                new RuleGroup(node.getPrerequisiteMode(), null, List.of()));
    }

    /**
     * Quita la regla del nodo: da de baja el árbol y las aristas planas, y lo
     * deja sin prerrequisitos (HU-59). Un pedido vacío es idempotente. Sin modo
     * en el pedido se conserva el vigente; los desbloqueos alcanzados no se tocan.
     * @param node nodo editable
     * @param requested modo pedido, o null para conservar el vigente
     * @param editedBy profesor que editó, o null sin autor
     * @return la regla vacía, con el modo resultante
     */
    private RulesResponse clearNodeRules(NodeEntity node, PrerequisiteMode requested, UUID editedBy) {
        UUID nodeId = node.getId();
        PrerequisiteMode currentMode = node.getPrerequisiteMode();
        PrerequisiteMode mode = requested != null ? requested : currentMode;
        List<UUID> currentIds = reader.prerequisitesOf(nodeId);
        RuleGroup currentRule = unlockRules.nodeRule(nodeId, currentMode);
        node.setPrerequisiteMode(mode);
        editor.replacePrerequisites(nodeId, Set.of());
        unlockRules.save(nodeId, RuleOwnerType.NODE, node.getSection().getRoadmap().getCourseCohortId(),
                new RuleGroup(mode, null, List.of()));
        List<String> changed = new ArrayList<>();
        if (mode != currentMode) {
            changed.add("prerequisiteMode");
        }
        if (!currentIds.isEmpty()) {
            changed.add("prerequisiteNodeIds");
        }
        if (unlockRules.isStructured(currentRule, RuleElementType.NODE)) {
            changed.add("unlockRule");
        }
        editLog.recordEdit(nodeId, editedBy, changed);
        return new RulesResponse(nodeId, mode, List.of(), null);
    }

    /**
     * Guarda modo y requisitos de la unidad o zona. Valida antes de escribir
     * (400 si el requisito no es otra unidad o zona vigente del mismo roadmap
     * o es ella misma, 409 si una contiene a la otra o si cierra un ciclo) y
     * serializa las ediciones del roadmap para evitar ciclos simultáneos.
     * @param sectionId unidad que exige los requisitos
     * @param req modo y requisitos
     * @return la regla efectiva
     */
    @Transactional
    public SectionRulesResponse updateSectionRules(UUID sectionId, SectionRulesRequest req) {
        SectionEntity section = editableSection(sectionId);
        UUID roadmapId = section.getRoadmap().getId();
        roadmaps.findByIdForUpdate(roadmapId);
        RuleGroup tree = unlockRules.fromRequest(req.mode(), req.prerequisiteSectionIds(), req.rule());
        if (tree.isEmpty()) {
            return clearSectionRules(section, req.mode());
        }
        unlockRules.requireSavable(tree);
        ruleLeaves.requireEligibleForSection(section, tree);
        // Solo las hojas de unidad caben en las aristas planas; las de nodo viven en el árbol.
        Set<UUID> wanted = new LinkedHashSet<>(tree.leavesOf(RuleElementType.SECTION, RuleElementType.SECTION));
        wanted.forEach(prerequisiteId -> sectionEditor.requireInRoadmap(sectionId, prerequisiteId, roadmapId));
        subsectionGuard.requireNoContainment(section, wanted);
        dependencies.assertNoCycle(RuleOwnerType.SECTION, sectionId, tree, "section.prerequisite-cycle");
        section.setPrerequisiteMode(tree.op());
        sectionEditor.replacePrerequisites(sectionId, wanted);
        unlockRules.save(sectionId, RuleOwnerType.SECTION, section.getRoadmap().getCourseCohortId(), tree);
        return new SectionRulesResponse(sectionId, tree.op(), List.copyOf(wanted), unlockRules.toDto(tree));
    }

    /**
     * Quita los requisitos de la unidad: da de baja el árbol y las aristas
     * planas (HU-58). Un pedido vacío es idempotente. Sin modo en el pedido se
     * conserva el vigente.
     * @param section unidad editable
     * @param requested modo pedido, o null para conservar el vigente
     * @return la regla vacía, con el modo resultante
     */
    private SectionRulesResponse clearSectionRules(SectionEntity section, PrerequisiteMode requested) {
        UUID sectionId = section.getId();
        PrerequisiteMode mode = requested != null ? requested : section.getPrerequisiteMode();
        section.setPrerequisiteMode(mode);
        sectionEditor.replacePrerequisites(sectionId, Set.of());
        unlockRules.save(sectionId, RuleOwnerType.SECTION, section.getRoadmap().getCourseCohortId(),
                new RuleGroup(mode, null, List.of()));
        return new SectionRulesResponse(sectionId, mode, List.of(), null);
    }

    /**
     * Sección con sus subsecciones vigentes anidadas a cualquier profundidad,
     * en orden entre hermanas.
     * @param section sección
     * @return el DTO
     */
    private SectionResponse toResponse(SectionEntity section) {
        return toResponse(section.toModel()).withSubsections(section.getSubsections().stream()
                .sorted(Comparator.comparingInt(SectionEntity::getSortOrder))
                .map(this::toResponse)
                .toList());
    }

    /**
     * Sección con los prerrequisitos vigentes de sus nodos y sus requisitos de unidad.
     * @param section sección
     * @return el DTO
     */
    private SectionResponse toResponse(Section section) {
        Map<UUID, List<UUID>> nodePrerequisites =
                reader.prerequisitesOf(section.getNodes().stream().map(Node::getId).toList());
        Map<UUID, List<UUID>> sectionPrerequisites = sectionReader.prerequisitesOf(List.of(section.getId()));
        Map<UUID, RuleDto> rules = new HashMap<>(unlockRules.nodeRulesOf(section.getNodes(), nodePrerequisites));
        rules.putAll(unlockRules.sectionRulesOf(List.of(section), sectionPrerequisites));
        return SectionResponse.from(section, nodePrerequisites,
                sectionPrerequisites.getOrDefault(section.getId(), List.of()), rules)
                .markingAiLocked(nodeAiLock.lockedAmong(section.getNodes().stream().map(Node::getId).toList()));
    }

    /**
     * Nodo con sus prerrequisitos vigentes.
     * @param node nodo
     * @return el DTO
     */
    private NodeResponse toResponse(Node node) {
        List<UUID> prerequisites = reader.prerequisitesOf(node.getId());
        return NodeResponse.from(node, prerequisites,
                unlockRules.nodeRuleDto(node.getId(), node.getPrerequisiteMode(), prerequisites))
                .withAiLocked(nodeAiLock.isLocked(node.getId()));
    }
}
