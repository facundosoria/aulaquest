package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.security.CohortOwnershipGuard;
import com.utn.tpi.roadmap.security.PlatformAccess;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.services.CourseOrganizationGuard;
import com.utn.tpi.roadmap.dtos.NodeDetailDto;
import com.utn.tpi.roadmap.dtos.UnitMaterialDtos.CourseMaterials;
import com.utn.tpi.roadmap.services.NodeDetailService;
import com.utn.tpi.roadmap.services.RoadmapRef;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import com.utn.tpi.roadmap.services.UnitMaterialService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Detalle de nodos (HU-05).
 * El alumno sale de {@code X-User-Id}; nunca de la URL ni del body (T-01.7).
 * El staff (ADMIN, PROFESSOR, GESTOR) revisa el nodo sin matrícula (#202).
 * Por curso se usa el roadmap principal; por {@code /roadmaps/{roadmapId}},
 * el pedido, con los mismos controles sobre su curso (T-17.2).
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Nodes")
@SuppressWarnings("PMD.CommentSize")
public class NodeController {

    /** Detalle con visibilidad por desbloqueo. */
    private final NodeDetailService nodeDetailService;

    /** Texto de OpenAPI del material por unidad, compartido por las dos rutas. */
    private static final String MATERIALS_DOC = "Una sola llamada a Courses por pedido. status de cada material: "
            + "PUBLISHED, DRAFT, NOT_AVAILABLE (Courses no lo devuelve, está despublicado o la unidad no está "
            + "anclada a una sección de Courses) o LOCKED (nodo no disponible, fuera de fecha o con prerrequisitos pendientes: solo "
            + "node_id, content_id y status). node_id es el nodo de lectura que vincula el material: es el "
            + "que se marca como leído con POST /nodes/{nodeId}/read. access_url viaja solo si está "
            + "desbloqueado y publicado. 403 student.not-enrolled si no está inscripto. Si Courses no "
            + "responde, el material desbloqueado sale NOT_AVAILABLE y la respuesta sigue siendo 200. "
            + "Las unidades ocultas o con ancestro oculto se omiten y no se consultan a Courses. Ejemplo: "
            + "{\"data\":{\"course_id\":\"...\",\"units\":[{\"section_id\":\"...\","
            + "\"name\":\"Unidad 1\",\"materials\":[{\"node_id\":\"...\",\"content_id\":\"...\","
            + "\"title\":\"Guía\",\"type\":\"FILE\",\"status\":\"PUBLISHED\",\"access_url\":\"https://...\"},"
            + "{\"node_id\":\"...\",\"content_id\":\"...\",\"status\":\"LOCKED\"}]}]}}";

    /** Material teórico por unidad (HU-46). */
    private final UnitMaterialService unitMaterialService;

    /** Ruta a roadmap: principal del curso o por id (T-17.2). */
    private final RoadmapResolver roadmaps;

    /** Ownership compartido de personas sobre la cohorte. */
    private final CohortOwnershipGuard cohortOwnership;

    /** Permission-based staff classification. */
    private final PlatformAccess access;

    /** Courses client used to verify the organization that owns a cohort. */
    private final CohortOwnershipClient ownership;

    /**
     * Detalle de un nodo del curso.
     * Desbloqueado: viaja completo. Bloqueado: solo id y estado.
     * El staff (ADMIN, PROFESSOR, GESTOR) ve cualquier nodo sin matrícula (#202).
     * El profesor solo revisa nodos de sus propias cohortes (T-01.4).
     * @param courseId curso de la URL
     * @param nodeId nodo consultado
     * @param viewerId X-User-Id que puso el Gateway
     * @param authentication identidad que dejó el filtro del Gateway
     * @return el detalle, completo u oculto según el desbloqueo
     */
    @GetMapping("/courses/{courseId}/nodes/{nodeId}")
    @RequirePermission(value = "roadmap.graph.read", legacyRoles = {"STUDENT", "ADMIN", "PROFESSOR", "GESTOR"})
    public NodeDetailDto detail(@PathVariable UUID courseId, @PathVariable UUID nodeId,
                                @AuthenticationPrincipal UUID viewerId, Authentication authentication) {
        RoadmapRef ref = roadmaps.ofCourse(courseId);
        CourseOrganizationGuard.requireVisible(ownership, ref.courseCohortId());
        cohortOwnership.requireProfessorOwner(ref.courseCohortId(), authentication);
        return nodeDetailService.detail(ref, nodeId, viewerId, isStaff());
    }

    /**
     * Detalle de un nodo de un roadmap por id (T-17.2). Mismos controles que
     * por curso; 404 si el roadmap no existe o el nodo no es suyo.
     * @param roadmapId roadmap de la URL
     * @param nodeId nodo consultado
     * @param viewerId X-User-Id que puso el Gateway
     * @param authentication identidad que dejó el filtro del Gateway
     * @return el detalle, completo u oculto según el desbloqueo
     */
    @GetMapping("/roadmaps/{roadmapId}/nodes/{nodeId}")
    @RequirePermission(value = "roadmap.graph.read", legacyRoles = {"STUDENT", "ADMIN", "PROFESSOR", "GESTOR"})
    public NodeDetailDto detailInRoadmap(@PathVariable UUID roadmapId, @PathVariable UUID nodeId,
                                         @AuthenticationPrincipal UUID viewerId, Authentication authentication) {
        RoadmapRef ref = roadmaps.ofRoadmap(roadmapId);
        CourseOrganizationGuard.requireVisible(ownership, ref.courseCohortId());
        cohortOwnership.requireProfessorOwner(ref.courseCohortId(), authentication);
        return nodeDetailService.detail(ref, nodeId, viewerId, isStaff());
    }

    /**
     * Staff revisa el nodo sin matrícula ni desbloqueo (#202).
     * @return true si el principal puede editar el grafo o es staff de plataforma
     */
    private boolean isStaff() {
        return access.isGraphEditor() || access.isPlatformStaff();
    }

    /**
     * Material teórico del curso agrupado por unidad (HU-46, T-46.1).
     * @param courseId curso de la URL
     * @param studentId X-User-Id que puso el Gateway
     * @return unidades con su material; el bloqueado viaja sin título ni URL
     */
    @GetMapping("/courses/{courseId}/materials")
    @Operation(summary = "Material teórico por unidad", description = MATERIALS_DOC)
    @RequirePermission(value = "roadmap.student-progress.read", legacyRoles = {Roles.STUDENT})
    @PreAuthorize(Roles.PERSONS_ONLY)
    public CourseMaterials materials(@PathVariable UUID courseId, @AuthenticationPrincipal UUID studentId) {
        return unitMaterialService.materialsOf(roadmaps.ofCourse(courseId), studentId);
    }

    /**
     * Material teórico de un roadmap por id, agrupado por unidad (T-17.2).
     * @param roadmapId roadmap de la URL
     * @param studentId X-User-Id que puso el Gateway
     * @return unidades con su material; el bloqueado viaja sin título ni URL
     */
    @GetMapping("/roadmaps/{roadmapId}/materials")
    @Operation(summary = "Material teórico por unidad de un roadmap",
            description = "Igual que GET /courses/{courseId}/materials para cualquier roadmap del curso; "
                    + "404 roadmap.not-found-by-id si no existe. " + MATERIALS_DOC)
    @RequirePermission(value = "roadmap.student-progress.read", legacyRoles = {Roles.STUDENT})
    @PreAuthorize(Roles.PERSONS_ONLY)
    public CourseMaterials materialsOfRoadmap(@PathVariable UUID roadmapId,
                                              @AuthenticationPrincipal UUID studentId) {
        return unitMaterialService.materialsOf(roadmaps.ofRoadmap(roadmapId), studentId);
    }
}
