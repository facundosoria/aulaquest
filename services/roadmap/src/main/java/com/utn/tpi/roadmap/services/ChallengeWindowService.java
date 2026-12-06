package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsProperties;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.ChallengeWindowResponse;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.models.AvailabilityWindow;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Resuelve la ventana de disponibilidad de un desafío en una cohorte (#269).
 * Interseca la ventana propia del roadmap con las condiciones DATE de Courses.
 * El cierre global de sección y nodo se conserva aunque la unidad tenga
 * condiciones por comisión; esas condiciones las evalúa el gate por alumno.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ChallengeWindowService {

    /** Cantidad de nodos esperada sin nodeId; más de uno es ambiguo. */
    private static final int SINGLE_NODE = 1;

    /** Repositorio de nodos. */
    private final NodeRepository nodes;

    /** Restricciones de unidad de Courses. */
    private final CourseRestrictionsClient restrictions;

    /** Configuración de zona horaria para condiciones DATE. */
    private final CourseRestrictionsProperties restrictionProperties;

    /**
     * Resuelve la ventana temporal efectiva de un desafío en un nodo concreto.
     * El {@code nodeId} desambigua cuando el desafío está vinculado a más de un
     * nodo de la cohorte (por ejemplo, en varios roadmaps).
     * @param courseCohortId cohorte del curso
     * @param challengeId desafío a consultar
     * @param nodeId nodo pedido, o {@code null} para resolver por desafío
     * @return ventana con from inclusivo y until exclusivo
     */
    @Transactional(readOnly = true)
    public ChallengeWindowResponse resolveWindow(UUID courseCohortId, UUID challengeId, UUID nodeId) {
        NodeEntity node = nodeOf(courseCohortId, challengeId, nodeId);
        AvailabilityWindow roadmap = AvailabilityWindow.of(node.getSection().getAvailableFrom(),
                node.getSection().getAvailableUntil(), node.getAvailableFrom(), node.getAvailableUntil());
        SectionGroupRestriction restriction = restrictionOf(node);
        AvailabilityWindow courses = coursesWindow(restriction);
        AvailabilityWindow effective = courses == null ? roadmap
                : AvailabilityWindow.of(courses.from(), courses.until(), roadmap.from(), roadmap.until());
        return new ChallengeWindowResponse(challengeId, courseCohortId,
                toOffset(effective.from()), toOffset(effective.until()));
    }

    /**
     * Nodo del desafío en la cohorte. Con {@code nodeId} exige que el nodo
     * pertenezca a esa cohorte y tenga el desafío; sin él, toma el primer
     * candidato, priorizando el roadmap principal si contiene el desafío.
     * @param courseCohortId cohorte del curso
     * @param challengeId desafío a consultar
     * @param nodeId nodo pedido, o {@code null}
     * @return el nodo resuelto
     */
    private NodeEntity nodeOf(UUID courseCohortId, UUID challengeId, UUID nodeId) {
        if (nodeId != null) {
            return requestedNode(courseCohortId, challengeId, nodeId);
        }
        List<NodeEntity> candidateNodes = nodes.findByCourseCohortIdAndChallengeId(courseCohortId, challengeId);
        if (candidateNodes.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "node.not-found", challengeId);
        }
        if (candidateNodes.size() > SINGLE_NODE) {
            log.warn("Desafío {} en la cohorte {} está en {} nodos; se usa el primer candidato {}. "
                            + "Enviar node_id para desambiguar.",
                    challengeId, courseCohortId, candidateNodes.size(), candidateNodes.get(0).getId());
        }
        return candidateNodes.get(0);
    }

    private NodeEntity requestedNode(UUID courseCohortId, UUID challengeId, UUID nodeId) {
        Optional<NodeEntity> requested = nodes.findById(nodeId)
                .filter(node -> node.getSection().getRoadmap().getCourseCohortId().equals(courseCohortId))
                .filter(node -> challengeId.equals(node.getChallengeId())
                        || acceptsRotatedChallenge(node, courseCohortId, challengeId));
        return requested.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "node.not-found", nodeId));
    }

    /**
     * Un nodo de recuperación abre un desafío del mismo pool que elige el gate: misma modalidad,
     * disponible y no dado de baja. La ventana es la del nodo de recuperación, porque el intento
     * se abre desde él; el desafío puede estar vinculado a otro nodo de la cohorte.
     * @param node nodo de recuperación que abre el intento
     * @param courseCohortId cohorte del nodo
     * @param challengeId desafío elegido para el intento
     * @return true si el nodo acepta ese desafío
     */
    private boolean acceptsRotatedChallenge(NodeEntity node, UUID courseCohortId, UUID challengeId) {
        return node.getLivesPolicy() == LivesPolicy.RECOVERY
                && nodes.findChallengeNodesByCourseCohortIdAndType(courseCohortId, node.getType())
                        .stream()
                        .anyMatch(candidate -> challengeId.equals(candidate.getChallengeId()));
    }

    private SectionGroupRestriction restrictionOf(NodeEntity node) {
        if (node.getSection() == null
                || node.getSection().getCourseSectionId() == null) {
            return null;
        }
        UUID sectionId = node.getSection().getCourseSectionId();
        Map<UUID, SectionGroupRestriction> map = restrictions.restrictionsOf(List.of(sectionId));
        return map.get(sectionId);
    }

    private AvailabilityWindow coursesWindow(SectionGroupRestriction restriction) {
        return CourseDateWindows.cohortWindow(restriction, restrictionProperties.zone());
    }

    private OffsetDateTime toOffset(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
