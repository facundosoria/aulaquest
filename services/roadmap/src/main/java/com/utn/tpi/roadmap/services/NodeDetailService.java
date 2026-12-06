package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.CourseMaterial;
import com.utn.tpi.roadmap.clients.courses.CoursesMaterialClient;
import com.utn.tpi.roadmap.clients.courses.MaterialPublicationStatus;
import com.utn.tpi.roadmap.clients.courses.MaterialUnavailableException;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.NodeDetailDto;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.models.AvailabilityWindow;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.SectionSource;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Detalle de un nodo de contenido para el alumno (HU-05, T-05.1).
 * El alumno sale del principal autenticado por el Gateway; nunca de la
 * URL ni del body (T-01.7). Solo lectura: no crea ni modifica nada.
 * Visible por desbloqueo (D-01) y disponibilidad; las reglas de inicio
 * del gate (vidas, lectura) no bloquean la vista.
 */
@Service
@RequiredArgsConstructor
public class NodeDetailService {

    /** Nodos vigentes. */
    private final NodeRepository nodes;

    /** Matrícula activa con fallback pull contra Courses (HU-48, T9). */
    private final EnrollmentResolver enrollmentResolver;

    /** Lecturas de contenido registradas. */
    private final ContentReadingRepository contentReadings;

    /** Reglas de desbloqueo del nodo: las mismas que decide el gate. */
    private final GateEvaluator gateEvaluator;

    /** Material de Courses por lote (HU-42): metadata y URL de acceso. */
    private final CoursesMaterialClient materials;

    /** Transacciones cortas alrededor de la lectura de la matrícula. */
    private final TransactionTemplate transactions;

    /**
     * Detalle del nodo con visibilidad por desbloqueo.
     * Desbloqueado: viaja el detalle completo. Bloqueado: solo id y estado.
     * @param ref roadmap que resolvió la ruta
     * @param nodeId nodo consultado
     * @param studentId alumno autenticado por el Gateway
     * @return el detalle, completo u oculto según el desbloqueo
     */
    public NodeDetailDto detail(RoadmapRef ref, UUID nodeId, UUID studentId) {
        return detail(ref, nodeId, studentId, false);
    }

    /**
     * Detalle para el alumno (HU-05) o para staff sin desbloqueo (#202).
     * @param ref roadmap que resolvió la ruta
     * @param nodeId nodo consultado
     * @param viewerId alumno o staff autenticado por el Gateway
     * @param staff si el principal es ADMIN, PROFESSOR o GESTOR
     * @return el detalle, completo u oculto
     */
    public NodeDetailDto detail(RoadmapRef ref, UUID nodeId, UUID viewerId, boolean staff) {
        transactions.executeWithoutResult(status -> requireInRoute(ref, nodeId));
        // Puede hacer fallback HTTP contra Courses: la transacción no queda
        // abierta mientras espera.
        if (!staff) {
            enrollmentResolver.requireEnrolled(ref.courseCohortId(), viewerId);
        }
        VisibleDetail visible = transactions.execute(status -> visibleDetail(ref, nodeId, viewerId, staff));
        return visible.material() == null
                ? visible.detail() : visible.detail().withMaterial(materialOf(visible.material()));
    }

    /**
     * Exige que el nodo exista y sea del roadmap de la ruta.
     * @param ref roadmap que resolvió la ruta
     * @param nodeId nodo consultado
     * @return el nodo
     */
    private NodeEntity requireInRoute(RoadmapRef ref, UUID nodeId) {
        UUID courseCohortId = ref.courseCohortId();
        NodeEntity node = nodes.findById(nodeId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "node.not-found", nodeId));
        RoadmapEntity owner = node.getSection().getRoadmap();
        // T-17.2: el nodo es del roadmap de la ruta. Por curso, uno de otro
        // curso sigue dando 403 node.out-of-course; el resto, 404.
        if (!ref.byRoadmap() && !owner.getCourseCohortId().equals(courseCohortId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "node.out-of-course", nodeId, courseCohortId);
        }
        if (!ref.contains(owner)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "node.not-found", nodeId);
        }
        return node;
    }

    private VisibleDetail visibleDetail(RoadmapRef ref, UUID nodeId, UUID viewerId, boolean staff) {
        UUID courseCohortId = ref.courseCohortId();
        NodeEntity node = requireInRoute(ref, nodeId);
        if (staff) {
            return staffDetail(node, courseCohortId);
        }
        if (!node.getSection().isVisibleToStudent()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "node.not-found", nodeId);
        }
        if (node.getType() != NodeType.CONTENT) {
            throw new ApiException(HttpStatus.CONFLICT, "node.not-content", nodeId);
        }
        AvailabilityWindow window = AvailabilityWindow.of(node.getSection().getAvailableFrom(),
                node.getSection().getAvailableUntil(), node.getAvailableFrom(), node.getAvailableUntil());
        if (!window.isOpenAt(Instant.now())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "date.restricted", nodeId);
        }
        if (!node.isAvailable() || gateEvaluator.unlockBlock(node, viewerId).isPresent()) {
            return new VisibleDetail(NodeDetailDto.locked(nodeId), null);
        }
        boolean readByMe = contentReadings.findByStudentIdAndNodeId(viewerId, nodeId).isPresent();
        return new VisibleDetail(NodeDetailDto.unlocked(nodeId, node.getName(), node.getType().name(),
                node.isMandatory(), readByMe, null, node.getChallengeId()), materialTarget(node, courseCohortId));
    }

    /**
     * Detalle para staff (#202): sin matrícula ni desbloqueo, cualquier tipo de
     * nodo. El material de Courses solo se pide para nodos de contenido.
     * @param node nodo consultado
     * @param courseCohortId cohorte de la URL
     * @return el detalle completo con el desafío del nodo
     */
    private VisibleDetail staffDetail(NodeEntity node, UUID courseCohortId) {
        MaterialTarget material = node.getType() == NodeType.CONTENT
                ? materialTarget(node, courseCohortId) : null;
        return new VisibleDetail(NodeDetailDto.unlocked(node.getId(), node.getName(), node.getType().name(),
                node.isMandatory(), false, null, node.getChallengeId()), material);
    }

    /**
     * Material vinculado al nodo (HU-42): solo se pide a Courses si la unidad
     * esta anclada a una seccion suya.
     * @param node nodo de contenido desbloqueado
     * @param courseCohortId cohorte de la URL
     * @return lo necesario para pedirlo, o null si el nodo no tiene material
     */
    private static MaterialTarget materialTarget(NodeEntity node, UUID courseCohortId) {
        UUID contentId = node.getContentId();
        UUID courseSectionId = node.getSection().getCourseSectionId();
        if (contentId == null || (courseSectionId == null
                && node.getSection().getRoadmap().getSectionSource() != SectionSource.OWN)) {
            return null;
        }
        return new MaterialTarget(courseCohortId, courseSectionId, contentId);
    }

    /**
     * Pide el material a Courses, sin transacción: un 404 viaja como no disponible.
     * @param target material vinculado al nodo
     * @return los metadatos del material
     */
    private NodeDetailDto.Material materialOf(MaterialTarget target) {
        UUID contentId = target.contentId();
        UUID courseCohortId = target.courseCohortId();
        UUID courseSectionId = target.courseSectionId();
        try {
            List<CourseMaterial> available = courseSectionId == null
                    ? materials.cohortMaterialOf(courseCohortId)
                    : materials.materialOf(courseCohortId, List.of(courseSectionId));
            return available.stream()
                    .filter(material -> contentId.equals(material.contentId()))
                    .findFirst()
                    .map(material -> toMaterial(material))
                    .orElseGet(() -> unavailable(contentId));
        } catch (MaterialUnavailableException e) {
            // Courses rechaza o no responde: el detalle sigue y el material viaja no
            // disponible, igual que un 404. Un fallo externo no rompe el detalle del nodo.
            return unavailable(contentId);
        } catch (ApiException e) {
            if (HttpStatus.NOT_FOUND.equals(e.getStatusCode())) {
                return unavailable(contentId);
            }
            throw e;
        }
    }

    /**
     * Material que Courses ya no devuelve: existe el vínculo pero no el recurso.
     * @param contentId material vinculado en el nodo
     * @return el material marcado como no disponible
     */
    private static NodeDetailDto.Material unavailable(UUID contentId) {
        return new NodeDetailDto.Material(contentId, null, null,
                MaterialPublicationStatus.NOT_AVAILABLE.name(), null, null);
    }

    /**
     * Pasa el material del cliente al DTO de la vista.
     * @param material material devuelto por Courses
     * @return los metadatos para el alumno
     */
    private static NodeDetailDto.Material toMaterial(CourseMaterial material) {
        return new NodeDetailDto.Material(material.contentId(), material.title(), material.type(),
                material.status().name(), material.accessUrl(), material.accessUrlExpiresAt());
    }

    /**
     * Detalle ya armado con la base y lo que falta pedirle a Courses.
     * @param detail detalle sin material
     * @param material material a pedir, o null
     */
    private record VisibleDetail(NodeDetailDto detail, MaterialTarget material) {
    }

    /**
     * Datos del nodo para pedir su material sin la entidad cargada.
     * @param courseCohortId cohorte de la URL
     * @param courseSectionId sección de Courses; null = de la cohorte
     * @param contentId material vinculado al nodo
     */
    private record MaterialTarget(UUID courseCohortId, UUID courseSectionId, UUID contentId) {
    }
}
