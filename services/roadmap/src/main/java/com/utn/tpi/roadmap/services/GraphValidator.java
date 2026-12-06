package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.CourseMaterial;
import com.utn.tpi.roadmap.clients.backoffice.ParUnavailableException;
import com.utn.tpi.roadmap.clients.courses.CourseParametersUnavailableException;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.CourseCohortsClient;
import com.utn.tpi.roadmap.clients.courses.CoursesMaterialClient;
import com.utn.tpi.roadmap.clients.courses.MaterialPublicationStatus;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogUnavailableException;
import com.utn.tpi.roadmap.clients.motor.MotorChallenge;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.security.PlatformAccess;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.AiRoles;
import com.utn.tpi.roadmap.models.AiRolesRequest;
import com.utn.tpi.roadmap.models.DifficultyKey;
import com.utn.tpi.roadmap.models.IconKey;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.SectionSource;
import com.utn.tpi.roadmap.models.ResourceType;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.services.groups.NodeVisibilityScope;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Validaciones del editor (HU-01, T-01.1): nombre único y desafío conocido.
 */
@SuppressWarnings({"PMD.GodClass", "PMD.CommentSize"})
@Service
@RequiredArgsConstructor
@Slf4j
public class GraphValidator {

    /** Secciones, para la unicidad del nombre. */
    private final SectionRepository sections;

    /** Nodos, para la unicidad del nombre. */
    private final NodeRepository nodes;

    /** Catálogo de desafíos del Motor. */
    private final MotorCatalogClient motorCatalog;

    /** Material de Courses por lote de sección (HU-04, T-04.2). */
    private final CoursesMaterialClient coursesMaterial;

    /** Restricciones de sección y de actividad de Courses (HU-44, T-44.1/3). */
    private final CourseRestrictionsClient restrictions;

    /** Cierre transitivo de los prerrequisitos de un nodo (regla (c)). */
    private final PrerequisiteGraphService graph;

    /** Aristas vigentes, para la re-validación en el sync (HU-17/HU-36). */
    private final NodePrerequisiteRepository prerequisites;

    /** Tope externo de reintentos por nodo (HU-41 CA2, T-32.4). */
    private final GraphNodeProperties nodeProperties;

    /** Parámetros efectivos de la cohorte (PAR-01, PAR-13). */
    private final EffectiveCourseParameterService courseParameters;

    /** Cohortes asignadas al docente, para usar desafíos de otros autores de la misma cohorte. */
    private final CourseCohortsClient courseCohorts;

    /** Permission-based platform staff access. */
    private final PlatformAccess access;

    /** Claves base de PAR-01, siempre válidas aunque Courses no responda. */
    private static final Set<String> BASE_DIFFICULTIES = Set.of("easy", "medium", "hard");

    /**
     * Nombre de sección único entre las activas (ignora la indicada).
     * @param roadmap roadmap
     * @param ignoreId a ignorar, o null en el alta
     * @param name nombre propuesto
     */
    public void requireUniqueSectionName(RoadmapEntity roadmap, UUID ignoreId, String name) {
        boolean taken = ignoreId == null
                ? sections.existsByRoadmapAndNameIgnoreCase(roadmap, name)
                : sections.existsByRoadmapAndNameIgnoreCaseAndIdNot(roadmap, name, ignoreId);
        if (taken) {
            throw new ApiException(HttpStatus.CONFLICT, "section.duplicate-name", name);
        }
    }

    /**
     * Nombre de nodo único entre los activos (ignora el indicado).
     * @param section sección
     * @param ignoreId a ignorar, o null en el alta
     * @param name nombre propuesto
     */
    public void requireUniqueNodeName(SectionEntity section, UUID ignoreId, String name) {
        boolean taken = ignoreId == null
                ? nodes.existsBySectionAndNameIgnoreCase(section, name)
                : nodes.existsBySectionAndNameIgnoreCaseAndIdNot(section, name, ignoreId);
        if (taken) {
            throw new ApiException(HttpStatus.CONFLICT, "node.duplicate-name", name);
        }
    }


    /**
     * Desafío válido sin cohorte conocida: solo acepta los del propio profesor.
     * @param nodeId editado, o null en el alta
     * @param type tipo resultante
     * @param challengeId desafío resultante
     * @param professorId profesor autenticado, o null en el camino interno
     * @return el detalle del Motor, o null si no se consultó
     */
    public MotorChallengeDetail requireKnownChallenge(UUID nodeId, NodeType type, UUID challengeId,
                                                      UUID professorId) {
        return requireKnownChallenge(nodeId, type, challengeId, professorId, null).orElse(null);
    }

    /**
     * Desafío válido contra el catálogo (T-01.1, HU-47). En el editor exige,
     * en este orden: que exista, que esté PUBLISHED o DRAFT, que lo pueda usar
     * el profesor autenticado (propio o de otro docente de la cohorte) y que su
     * tipo coincida con el del nodo. Si el Motor no responde la validación no
     * se degrada: sube como indisponibilidad y no se guarda el nodo.
     * Devuelve el detalle ya resuelto para que el alta y la edición no vuelvan a
     * preguntarle al Motor si el desafío sigue en borrador.
     * @param nodeId editado, o null en el alta
     * @param type tipo resultante
     * @param challengeId desafío resultante
     * @param professorId profesor autenticado, o null en el camino interno
     * @param courseCohortId cohorte del nodo, o null si no se conoce
     * @return el detalle del desafío, o vacío si el nodo no lleva desafío o el
     *         camino interno no pudo consultarlo
     * @throws ApiException 400 tipo incompatible, 403 ajeno, 404 desconocido,
     *         409 archivado u otro estado no asignable, 503 si el Motor no responde
     */
    public Optional<MotorChallengeDetail> requireKnownChallenge(UUID nodeId, NodeType type, UUID challengeId,
                                                               UUID professorId, UUID courseCohortId) {
        return requireKnownChallenge(nodeId, type, challengeId, professorId, courseCohortId, false);
    }

    /**
     * Validates a challenge already linked to a source node the caller is authorized to clone.
     * @param nodeId target node, or null on create
     * @param type target node type
     * @param challengeId source challenge
     * @param professorId authenticated professor
     * @param courseCohortId destination cohort
     * @return the validated challenge detail
     */
    public Optional<MotorChallengeDetail> requireKnownChallengeForClone(UUID nodeId, NodeType type,
                                                                        UUID challengeId, UUID professorId,
                                                                        UUID courseCohortId) {
        return requireKnownChallenge(nodeId, type, challengeId, professorId, courseCohortId, true);
    }

    private Optional<MotorChallengeDetail> requireKnownChallenge(UUID nodeId, NodeType type, UUID challengeId,
                                                                 UUID professorId, UUID courseCohortId,
                                                                 boolean sourceOwnershipAuthorized) {
        if (!type.supportsChallengeConfig()) {
            if (challengeId != null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "node.challenge-unexpected", nodeId);
            }
            return Optional.empty();
        }
        if (challengeId == null) {
            if (type.isChallenge()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "node.challenge-required", nodeId);
            }
            return Optional.empty();
        }
        if (professorId == null) {
            return requireKnownChallengeWithoutActor(challengeId);
        }
        MotorChallengeDetail detail = motorCatalog.findChallenge(challengeId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "node.challenge-unknown", challengeId));
        if (!detail.isAssignable()) {
            throw new ApiException(HttpStatus.CONFLICT, "node.challenge-not-published", challengeId);
        }
        if (!sourceOwnershipAuthorized && !usableBy(challengeId, professorId, detail, courseCohortId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "node.challenge-not-owner", challengeId);
        }
        if (type.isChallenge() && detail.nodeType() != type) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "node.challenge-type-mismatch", challengeId);
        }
        return Optional.of(detail);
    }

    /**
     * Camino interno sin actor (seeder, simulación, sync): confirma que el Motor
     * conozca el desafío y devuelve su estado; degrada con aviso si no responde.
     * @param challengeId desafío a validar
     * @return el detalle con su estado, o vacío si el Motor no respondió
     */
    private Optional<MotorChallengeDetail> requireKnownChallengeWithoutActor(UUID challengeId) {
        try {
            return Optional.of(motorCatalog.findChallenge(challengeId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "node.challenge-unknown", challengeId)));
        } catch (MotorCatalogUnavailableException e) {
            log.warn("Validación de desafío sin actor degradada: {}", e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * El profesor puede usar el desafío si es ADMIN, si es su autor o si el
     * desafío es de la misma cohorte del nodo y Courses se la asignó. El pool ofrece más que esto:
     * también los de otras cohortes asignadas, que aquí dan {@code false}; esos se usan después de
     * {@code copy-to-cohort} (ADR-owner-cohort).
     * @param challengeId desafío
     * @param professorId profesor autenticado
     * @param detail detalle del catálogo
     * @param courseCohortId cohorte del nodo, o null si no se conoce
     * @return true si el profesor puede asignar el desafío
     * @throws MotorCatalogUnavailableException si el Motor no responde el pool
     */
    private boolean usableBy(UUID challengeId, UUID professorId, MotorChallengeDetail detail,
                             UUID courseCohortId) {
        // Solo ADMIN es global; GESTOR y docentes dependen de la asignación a la cohorte (ADR-owner-cohort).
        return access.isCohortAdmin() || professorId.equals(authorOf(challengeId, detail))
                || sharesAssignedCohort(challengeId, professorId, detail, courseCohortId);
    }

    /**
     * El desafío pertenece a la cohorte del nodo y el docente la tiene asignada.
     * @param challengeId desafío
     * @param professorId profesor autenticado
     * @param detail detalle del catálogo
     * @param courseCohortId cohorte del nodo, o null si no se conoce
     * @return true si comparten una cohorte asignada
     */
    private boolean sharesAssignedCohort(UUID challengeId, UUID professorId, MotorChallengeDetail detail,
                                         UUID courseCohortId) {
        if (courseCohortId == null || !detail.isPublished()) {
            // ponytail: los borradores ajenos no están en el pool (solo lista publicados).
            return false;
        }
        // Solo la cohorte del nodo, no el catálogo entero, en cada alta o edición.
        boolean sameCohort = motorCatalog.fetchPublishedChallenges(courseCohortId).stream()
                .anyMatch(c -> challengeId.equals(c.id()));
        return sameCohort && courseCohorts.activeCohortIds(professorId).contains(courseCohortId);
    }

    /**
     * Autor del desafío: lo dice el detalle o, si no lo informa, el listado del
     * estado del desafío (mismo cliente del pool).
     * @param challengeId desafío
     * @param detail detalle del catálogo
     * @return el autor, o null si el Motor no lo informa
     */
    private UUID authorOf(UUID challengeId, MotorChallengeDetail detail) {
        if (detail.authorId() != null) {
            return detail.authorId();
        }
        List<MotorChallenge> listed = detail.isPublished()
                ? motorCatalog.fetchPublishedChallenges()
                : motorCatalog.fetchDraftChallenges();
        return listed.stream()
                .filter(challenge -> challengeId.equals(challenge.id()))
                .map(MotorChallenge::authorId)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    /**
     * Material vinculable (HU-04, T-04.2): publicado y en el lote de la sección
     * de Courses de la unidad, que solo trae material de la cohorte. Sin
     * Courses no se vincula: la indisponibilidad sube como 503.
     * @param courseCohortId cohorte del roadmap
     * @param courseSectionId sección de Courses de la unidad; null si no hay
     * @param contentId material a vincular
     * @param sectionSource origen de las secciones del roadmap
     */
    public void requireLinkableContent(UUID courseCohortId, UUID courseSectionId, UUID contentId,
                                       SectionSource sectionSource) {
        if (courseSectionId == null) {
            if (sectionSource != SectionSource.OWN) {
                throw new ApiException(HttpStatus.CONFLICT, "node.content-section-not-synced", contentId);
            }
            CourseMaterial cohortMaterial = coursesMaterial.cohortMaterialOf(courseCohortId).stream()
                    .filter(candidate -> contentId.equals(candidate.contentId()))
                    .findFirst()
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "node.content-unknown", contentId));
            requirePublished(cohortMaterial, contentId);
            return;
        }
        CourseMaterial material = coursesMaterial.materialOf(courseCohortId, List.of(courseSectionId)).stream()
                .filter(candidate -> contentId.equals(candidate.contentId()))
                .findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "node.content-unknown", contentId));
        requirePublished(material, contentId);
    }

    private static void requirePublished(CourseMaterial material, UUID contentId) {
        if (material.status() != MaterialPublicationStatus.PUBLISHED) {
            throw new ApiException(HttpStatus.CONFLICT, "node.content-not-published", contentId);
        }
    }

    /**
     * Un nodo de contenido solo cambia de unidad si su material sigue siendo de
     * la sección de Courses de la unidad destino (HU-04, T-04.2). Un nodo sin
     * material vinculado se mueve sin consultar Courses.
     * @param destination unidad destino
     * @param node nodo que se mueve
     */
    public void requireMovableContent(SectionEntity destination, NodeEntity node) {
        if (node.getContentId() != null) {
            requireLinkableContent(destination.getRoadmap().getCourseCohortId(),
                    destination.getCourseSectionId(), node.getContentId(),
                    destination.getRoadmap().getSectionSource());
        }
    }

    /**
     * Un nodo de contenido disponible necesita material: {@code content_id} de
     * Courses o una {@code resource_url}. Un nodo no disponible puede quedar
     * como placeholder para completar después (contrato de contenido por cohorte).
     * @param node nodo con el tipo, la disponibilidad y el material ya aplicados
     * @throws ApiException 409 {@code node.content-required} si queda disponible sin material
     */
    public void requireContentReady(NodeEntity node) {
        if (node.getType() == NodeType.CONTENT && node.isAvailable()
                && !node.hasMaterial()) {
            // Por nombre: en el alta el nodo todavía no se guardó y su id es null.
            throw new ApiException(HttpStatus.CONFLICT, "node.content-required", node.getName());
        }
    }

    /**
     * Los asistentes pedidos tienen que existir en el catálogo. Un elemento nulo o desconocido
     * responde 400 antes de tocar el nodo o de consultar servicios remotos.
     * @param request asistentes del cuerpo, con la ausencia y el {@code null} explícito ya
     *                distinguidos; se salta cuando el campo no vino o el nodo hereda
     * @throws ApiException 400 si alguno no está en el catálogo
     */
    public void requireAiRolesKnown(AiRolesRequest request) {
        if (request == null || !request.present() || request.roles() == null) {
            return;
        }
        List<String> unknown = request.roles().stream()
                .filter(role -> role == null || !AiRoles.CATALOG.contains(role))
                .toList();
        if (!unknown.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "node.ai-role-unknown", unknown);
        }
    }

    /**
     * Solo un desafío puede eximirse de vidas (T-15.4).
     * @param nodeId editado, o null en el alta
     * @param type tipo resultante
     * @param livesPolicy política resultante
     */
    public void requireLivesPolicyFits(UUID nodeId, NodeType type, LivesPolicy livesPolicy) {
        if (livesPolicy != LivesPolicy.STANDARD && !type.isChallenge()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "node.lives-policy-requires-challenge", nodeId);
        }
    }

    /**
     * Para una edición: si el nodo deja de ser de
     * recuperación y era el último, se rechaza. Cambiarle el tipo a uno que no
     * es desafío también lo saca de recuperación, porque ese tipo no admite la
     * política. Los cambios que no tocan la recuperación pasan igual.
     * @param roadmap roadmap del nodo
     * @param nodeId nodo editado
     * @param currentPolicy política vigente leída de la base después del lock
     * @param livesPolicy política resultante
     * @throws ApiException 409 si era el último nodo de recuperación del roadmap
     */
    public void requireRecoveryNodeKeptOnUpdate(RoadmapEntity roadmap, UUID nodeId,
            LivesPolicy currentPolicy, LivesPolicy livesPolicy) {
        // Un tipo que no es desafío no puede conservar RECOVERY: `requireLivesPolicyFits` ya
        // respondió 400 antes que esta regla, así que alcanza con mirar la política resultante.
        boolean staysRecovery = livesPolicy == LivesPolicy.RECOVERY;
        if (currentPolicy == LivesPolicy.RECOVERY && !staysRecovery
                && !hasOtherRecoveryNode(roadmap, nodeId)) {
            throw recoveryNodeRequired(roadmap);
        }
    }

    /**
     * Apagar un nodo de recuperación no puede dejar al roadmap sin ninguno iniciable.
     * @param roadmap roadmap del nodo
     * @param nodeId nodo que se apaga
     * @param currentPolicy política vigente leída de la base con el lock tomado
     * @throws ApiException 409 si era la última recuperación iniciable del roadmap
     */
    public void requireRecoveryNodeKeptOnDisable(RoadmapEntity roadmap, UUID nodeId,
            LivesPolicy currentPolicy) {
        if (currentPolicy == LivesPolicy.RECOVERY && !hasOtherRecoveryNode(roadmap, nodeId)) {
            throw recoveryNodeRequired(roadmap);
        }
    }

    /**
     * La baja de una unidad se lleva sus nodos: si entre ellos está el último de
     * recuperación del roadmap, la unidad tampoco se puede borrar.
     * @param roadmap roadmap de la unidad
     * @param removedIds nodos que la baja se lleva
     * @throws ApiException 409 si el roadmap quedaría sin recuperación
     */
    public void requireRecoveryNodeKeptOnSectionDelete(RoadmapEntity roadmap, List<UUID> removedIds) {
        if (removedIds.isEmpty()) {
            return;
        }
        // Una consulta cuenta los RECOVERY que se lleva la baja: las colecciones en memoria no ven
        // un cambio confirmado por otra transacción después de cargarlas.
        if (nodes.countRecoveryNodesIn(roadmap.getId(), removedIds) == 0) {
            return;
        }
        if (nodes.countRecoveryNodesExcludingIds(roadmap.getId(), removedIds) == 0) {
            throw recoveryNodeRequired(roadmap);
        }
    }

    private boolean hasOtherRecoveryNode(RoadmapEntity roadmap, UUID ignoredId) {
        // Consulta a la base: las colecciones cargadas antes del lock pueden no ver el
        // cambio que otra transacción acaba de confirmar.
        return nodes.countRecoveryNodesExcludingIds(roadmap.getId(), List.of(ignoredId)) > 0;
    }

    private static ApiException recoveryNodeRequired(RoadmapEntity roadmap) {
        return new ApiException(HttpStatus.CONFLICT, "roadmap.recovery-node-required", roadmap.getName());
    }

    /**
     * Los reintentos no superan el tope de PAR-13 de la cohorte (HU-41 CA2, T-32.4).
     * Si Courses no trae el valor, cae a la configuración local.
     * @param nodeId editado, o null en el alta
     * @param courseCohortId cohorte del nodo
     * @param retriesAllowed reintentos resultantes, o null si no se configuraron
     */
    @SuppressWarnings("PMD.NullAssignment")
    public void requireRetriesFit(UUID nodeId, UUID courseCohortId, Integer retriesAllowed) {
        if (retriesAllowed == null) {
            return;
        }
        Integer maxRetries;
        try {
            maxRetries = courseParameters.maxRetries(courseCohortId);
        } catch (ParUnavailableException | CourseParametersUnavailableException unavailable) {
            maxRetries = null;
        }
        if (maxRetries == null) {
            maxRetries = nodeProperties.maxRetries();
        }
        if (maxRetries != null && retriesAllowed > maxRetries) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "node.retries-out-of-range", nodeId, maxRetries);
        }
    }

    /**
     * La dificultad solo existe en desafíos y exámenes, y debe ser una clave de PAR-01.
     * @param nodeId editado, o null en el alta
     * @param courseCohortId cohorte del nodo
     * @param difficulty clave pedida, o null
     */
    public void requireDifficultyFits(UUID nodeId, UUID courseCohortId, String difficulty) {
        if (difficulty == null) {
            return;
        }
        String normalized = DifficultyKey.normalize(difficulty);
        if (BASE_DIFFICULTIES.contains(normalized)) {
            return;
        }
        if (!courseParameters.isDifficultyCatalogAvailable(courseCohortId)) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "courses.parameters-unavailable");
        }
        if (!courseParameters.hasDifficulty(courseCohortId, normalized)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "node.difficulty-unknown", nodeId, difficulty);
        }
    }

    /**
     * Un examen necesita un cierre efectivo: sin tiempo límite el Motor muestra el feedback
     * de inmediato y la marca de examen pierde su efecto.
     * @param nodeId editado, o null en el alta
     * @param type tipo resultante
     * @param timeLimitMinutes tiempo límite resultante
     */
    public void requireExamTimeLimit(UUID nodeId, NodeType type, Integer timeLimitMinutes) {
        if (type == NodeType.EXAM && (timeLimitMinutes == null || timeLimitMinutes <= 0)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "node.exam-time-limit-required", nodeId);
        }
    }

    /**
     * El ícono del catálogo de desafíos solo va en desafíos y exámenes (HU-43, T-32.5).
     * @param nodeId editado, o null en el alta
     * @param type tipo resultante
     * @param iconKey ícono pedido, o null si no se pidió
     */
    public void requireIconFits(UUID nodeId, NodeType type, IconKey iconKey) {
        if (iconKey != null && !type.acceptsIcon()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "node.icon-requires-challenge", nodeId);
        }
    }

    /**
     * El material externo solo vive en nodos de contenido (HU-41, T-41.2),
     * y su tipo exige su URL.
     * @param nodeId editado, o null en el alta
     * @param type tipo resultante
     * @param resourceUrl URL resultante
     * @param resourceType tipo resultante
     */
    public void requireResourceFits(UUID nodeId, NodeType type, String resourceUrl, ResourceType resourceType) {
        if (type != NodeType.CONTENT && (resourceUrl != null || resourceType != null)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "node.resource-unexpected", nodeId);
        }
        if (resourceType != null && resourceUrl == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "node.resource-type-without-url", nodeId);
        }
    }

    /**
     * La ventana de disponibilidad, si viene completa, tiene que abrir antes de cerrar.
     * Las dos fechas son opcionales por separado: {@code available_from} sin
     * {@code available_until} abre en una fecha y no cierra, y al revés.
     * @param elementId sección o nodo editado, o null en el alta
     * @param availableFrom inicio de la ventana, o null
     * @param availableUntil fin de la ventana, o null
     */
    public void requireAvailabilityWindow(Object elementId, Instant availableFrom, Instant availableUntil) {
        if (availableFrom != null && availableUntil != null && !availableFrom.isBefore(availableUntil)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "graph.availability-window-invalid", elementId);
        }
    }

    /**
     * Regla (c): un prerrequisito no puede quedar fuera del alcance de
     * visibilidad del nodo que lo exige. Valida el cierre transitivo de los
     * prerrequisitos propuestos contra las restricciones por comisión de
     * Courses de la sección y de la actividad de cada nodo. Si Courses no responde, la
     * arista no se guarda: no se puede afirmar que sea válida.
     * @param nodeId nodo que exige los prerrequisitos
     * @param prerequisiteNodeIds prerrequisitos propuestos, directos
     * @throws ApiException 404 si el nodo no existe; 409 si algún prerrequisito
     *         (directo o transitivo) queda fuera del alcance; 503 si Courses no responde
     */
    public void requirePrerequisitesInScope(UUID nodeId, Collection<UUID> prerequisiteNodeIds) {
        if (prerequisiteNodeIds.isEmpty()) {
            return;
        }
        NodeEntity node = nodes.findById(nodeId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "node.not-found", nodeId));
        Set<UUID> closure = graph.transitivePrerequisites(prerequisiteNodeIds);
        Map<UUID, NodeVisibilityScope> scopes = scopesOf(involvedNodes(node, closure));
        NodeVisibilityScope nodeScope = scopes.get(nodeId);
        for (UUID prerequisiteId : new TreeSet<>(closure)) {
            NodeVisibilityScope prerequisiteScope = scopes.get(prerequisiteId);
            if (prerequisiteScope != null && !prerequisiteScope.covers(nodeScope)) {
                throw new ApiException(HttpStatus.CONFLICT, "node.prerequisite-out-of-scope", nodeId, prerequisiteId);
            }
        }
    }

    /**
     * Aristas vigentes de la cohorte cuyo prerrequisito quedó fuera del
     * alcance de visibilidad del nodo que lo exige (regla (c)). Las usa el
     * sync para darlas de baja lógica. No mira aristas de nodos de baja.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return los identificadores de las aristas fuera de alcance
     * @throws ApiException 503 si Courses no responde
     */
    public List<UUID> findOutOfScopeEdges(UUID courseCohortId) {
        List<NodeEntity> cohortNodes = nodes.findActiveByCohort(courseCohortId);
        if (cohortNodes.isEmpty()) {
            return List.of();
        }
        Map<UUID, NodeEntity> byId = cohortNodes.stream()
                .collect(Collectors.toMap(NodeEntity::getId, Function.identity(), (first, second) -> first));
        Map<UUID, NodeVisibilityScope> scopes = scopesOf(cohortNodes);
        List<UUID> outOfScope = new ArrayList<>();
        for (NodePrerequisiteEntity edge : prerequisites.findByNodeIdIn(byId.keySet())) {
            NodeEntity dependent = byId.get(edge.getNodeId());
            NodeEntity prerequisite = byId.get(edge.getPrerequisiteNodeId());
            if (dependent != null && prerequisite != null
                    && !scopes.get(prerequisite.getId()).covers(scopes.get(dependent.getId()))) {
                outOfScope.add(edge.getId());
            }
        }
        return outOfScope;
    }

    /**
     * Nodos cuya visibilidad hay que resolver: el nodo que exige y todo su
     * cierre transitivo de prerrequisitos.
     * @param node nodo que exige
     * @param prerequisiteIds cierre transitivo de prerrequisitos
     * @return los nodos involucrados, sin repetir
     */
    private List<NodeEntity> involvedNodes(NodeEntity node, Set<UUID> prerequisiteIds) {
        List<NodeEntity> involved = new ArrayList<>();
        involved.add(node);
        involved.addAll(nodes.findAllById(prerequisiteIds));
        return involved;
    }

    /**
     * Alcance de visibilidad de cada nodo, leyendo de Courses las restricciones
     * de las secciones involucradas, una sola vez por lote. La actividad del
     * nodo exige el {@code course_activity_id} de Courses, que Roadmap no tiene
     * (su {@code content_id} es un id de contenido): el alcance lo define la
     * sección.
     * @param involved nodos a resolver
     * @return alcance por nodo
     * @throws ApiException 503 si Courses no responde
     */
    private Map<UUID, NodeVisibilityScope> scopesOf(Collection<NodeEntity> involved) {
        List<UUID> sectionIds = involved.stream()
                .map(node -> node.getSection().getCourseSectionId())
                .filter(Objects::nonNull).distinct().toList();
        Map<UUID, SectionGroupRestriction> sectionRestrictions = sectionIds.isEmpty()
                ? Map.of() : restrictions.restrictionsOf(sectionIds);
        return involved.stream().collect(Collectors.toMap(NodeEntity::getId,
                node -> NodeVisibilityScope.ofTargets(node.getSection().getCourseSectionId(), null,
                        sectionRestrictions, Map.of()), (first, second) -> first));
    }
}
