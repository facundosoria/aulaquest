package com.utn.tpi.roadmap.controllers;

import com.utn.tpi.roadmap.services.CourseOrganizationGuard;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.security.PlatformAccess;
import com.utn.tpi.roadmap.security.StudentViewer;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GateDtos.NodeAiPolicy;
import com.utn.tpi.roadmap.dtos.StudentNodeExceptionDtos;
import com.utn.tpi.roadmap.dtos.GraphDtos.AvailabilityRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.ContentLinkRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.CloneNodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.MandatoryRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.ItemEffectsRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.MandatoryResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.MoveNodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodePatch;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.PrerequisiteRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.PrerequisiteResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.RoadmapResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.RulesRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.RulesResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionPatch;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRulesRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRulesResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.UsesAiRequest;
import com.utn.tpi.roadmap.dtos.NodeEditLogDtos.EditLogEntry;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.NodeCreationIdempotencyService;
import com.utn.tpi.roadmap.services.NodeEditLogService;
import com.utn.tpi.roadmap.services.RoadmapRef;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import com.utn.tpi.roadmap.services.StudentNodeExceptionService;
import com.utn.tpi.roadmap.services.groups.GroupSelectionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Vista y editor del grafo del roadmap.
 * Editar: ADMIN o PROFESSOR dueño de la cohorte (T-01.4, validado contra
 * Courses/Tema 02); el resto escribe con 403 y sin cambios.
 * Las rutas por curso resuelven el roadmap principal; las de
 * {@code /roadmaps/{roadmapId}} el pedido, con los mismos controles sobre su
 * curso (HT-17, T-17.2).
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Roadmap graph")
@SuppressWarnings("PMD.AvoidDuplicateLiterals")
public class GraphController {

    /** Staff or administrator access. */
    private final PlatformAccess access;

    /** Lógica del editor. */
    private final GraphService graphService;

    /** Dueño de la cohorte (Courses/Tema 02). */
    private final CohortOwnershipClient ownership;

    /** Log de edición de nodos (HU-41, CA6, T-41.4). */
    private final NodeEditLogService editLogService;

    /** Comisión con la que el alumno ve el recorrido (HU-44, T-44.2). */
    private final GroupSelectionService groupSelection;

    /** Matrícula activa del alumno, con fallback pull contra Courses. */
    private final EnrollmentResolver enrollmentResolver;

    /** Ruta a roadmap: principal del curso o por id (T-17.2). */
    private final RoadmapResolver roadmaps;

    /** Idempotent node creation when the client sends an Idempotency-Key (#413). */
    private final NodeCreationIdempotencyService nodeCreationIdempotency;

    /** Excepciones por alumno de un nodo: reabren el desafío a alumnos puntuales. */
    private final StudentNodeExceptionService studentExceptions;

    /**
     * Roadmap de la cohorte; {@code /courses/{courseId}} es contrato externo.
     * El alumno lo ve por comisión (T-44.2).
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param groupId comisión: la del alumno, o el filtro que pide el staff
     * @param authentication identidad que dejó el filtro del Gateway
     * @return secciones y nodos
     */
    @GetMapping("/courses/{courseId}")
    @RequirePermission(value = "roadmap.graph.read", legacyRoles = {"STUDENT", "ADMIN", "PROFESSOR", "GESTOR"})
    public RoadmapResponse getRoadmap(@PathVariable("courseId") UUID courseCohortId,
                                      @RequestParam(name = "group_id", required = false) UUID groupId,
                                      Authentication authentication) {
        CourseOrganizationGuard.requireVisible(ownership, courseCohortId);
        return roadmapFor(roadmaps.ofCourse(courseCohortId), groupId, authentication);
    }

    /**
     * Un roadmap del curso por id, principal o no (T-17.2). Mismos controles
     * que {@code /courses/{courseId}} sobre su curso; 404 si no existe.
     * @param roadmapId roadmap
     * @param groupId comisión: la del alumno, o el filtro que pide el staff
     * @param authentication identidad que dejó el filtro del Gateway
     * @return secciones y nodos
     */
    @GetMapping("/roadmaps/{roadmapId}")
    @RequirePermission(value = "roadmap.graph.read", legacyRoles = {"STUDENT", "ADMIN", "PROFESSOR", "GESTOR"})
    @Operation(summary = "Roadmap por id",
            description = "Igual que GET /courses/{courseId}, pero para cualquier roadmap del curso (HT-17). "
                    + "404 roadmap.not-found-by-id si no existe.")
    public RoadmapResponse getRoadmapById(@PathVariable UUID roadmapId,
                                          @RequestParam(name = "group_id", required = false) UUID groupId,
                                          Authentication authentication) {
        return roadmapFor(roadmaps.ofRoadmap(roadmapId), groupId, authentication);
    }

    /**
     * Roadmap resuelto; el alumno lo ve por comisión (T-44.2) y el staff,
     * completo o filtrado por la comisión que pida.
     * @param ref roadmap que resolvió la ruta
     * @param groupId comisión elegida; opcional
     * @param authentication identidad que dejó el filtro del Gateway
     * @return secciones y nodos
     */
    private RoadmapResponse roadmapFor(RoadmapRef ref, UUID groupId, Authentication authentication) {
        RoadmapResponse roadmap = graphService.getRoadmap(ref);
        return StudentViewer.idOf(authentication, access)
                .map(studentId -> {
                    enrollmentResolver.requireEnrolled(ref.courseCohortId(), studentId);
                    return groupSelection.selectionFor(ref, studentId, groupId)
                            .map(roadmap::forGroup)
                            .orElseGet(roadmap::visibleOnly);
                })
                .orElseGet(() -> groupId == null ? roadmap
                        : roadmap.forStaffGroup(groupSelection.sectionIdsForStaff(ref, groupId)));
    }

    /**
     * Alta de sección.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param professorId X-User-Id que puso el Gateway
     * @param req datos
     * @return la sección
     */
    @PostMapping("/courses/{courseId}/sections")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public SectionResponse createSection(@PathVariable("courseId") UUID courseCohortId,
                                         @AuthenticationPrincipal UUID professorId,
                                         @Valid @RequestBody SectionRequest req) {
        requireOwner(courseCohortId, professorId);
        return graphService.createSection(courseCohortId, req);
    }

    /**
     * Alta de sección en un roadmap por id (T-17.2): mismo rol y dueño del
     * curso del roadmap; 404 si no existe.
     * @param roadmapId roadmap
     * @param professorId X-User-Id que puso el Gateway
     * @param req datos
     * @return la sección
     */
    @PostMapping("/roadmaps/{roadmapId}/sections")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public SectionResponse createSectionInRoadmap(@PathVariable UUID roadmapId,
                                                  @AuthenticationPrincipal UUID professorId,
                                                  @Valid @RequestBody SectionRequest req) {
        RoadmapRef ref = roadmaps.ofRoadmap(roadmapId);
        requireOwner(ref.courseCohortId(), professorId);
        return graphService.createSection(ref, req);
    }

    /**
     * Edición de sección.
     * @param sectionId sección
     * @param professorId X-User-Id que puso el Gateway
     * @param req datos
     * @return la sección
     */
    @PutMapping("/sections/{sectionId}")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public SectionResponse updateSection(@PathVariable UUID sectionId,
                                         @AuthenticationPrincipal UUID professorId,
                                         @Valid @RequestBody SectionRequest req) {
        requireOwner(graphService.cohortOfSection(sectionId), professorId);
        return graphService.updateSection(sectionId, req);
    }

    /**
     * Edición parcial de sección: null no toca el campo (T-01.1).
     * @param sectionId sección
     * @param professorId X-User-Id que puso el Gateway
     * @param req cambios
     * @return la sección
     */
    @PatchMapping("/sections/{sectionId}")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public SectionResponse patchSection(@PathVariable UUID sectionId,
                                        @AuthenticationPrincipal UUID professorId,
                                        @Valid @RequestBody SectionPatch req) {
        requireOwner(graphService.cohortOfSection(sectionId), professorId);
        return graphService.patchSection(sectionId, req);
    }

    /**
     * Restaura el inicio y el fin que el profesor borró de una unidad (HU-64):
     * vuelven con su nombre por defecto y sin texto.
     * @param sectionId unidad
     * @param professorId X-User-Id que puso el Gateway
     * @return los nodos creados; vacía si no le faltaba ninguno
     */
    @PostMapping("/sections/{sectionId}/boundaries")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Restaurar el inicio y el fin de una unidad",
            description = "Crea el START («Bienvenidos») y el END («Felicitaciones») que le falten a la unidad. "
                    + "400 section.boundaries-subsection si es una subsección.")
    public List<NodeResponse> restoreBoundaries(@PathVariable UUID sectionId,
                                                @AuthenticationPrincipal UUID professorId) {
        requireOwner(graphService.cohortOfSection(sectionId), professorId);
        return graphService.restoreBoundaries(sectionId);
    }

    /**
     * Baja lógica de sección.
     * @param sectionId sección
     * @param professorId X-User-Id que puso el Gateway
     */
    @DeleteMapping("/sections/{sectionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public void deleteSection(@PathVariable UUID sectionId, @AuthenticationPrincipal UUID professorId) {
        UUID courseCohortId = graphService.cohortOfSection(sectionId);
        requireOwner(courseCohortId, professorId);
        requireCourseNotArchived(courseCohortId);
        graphService.deleteSection(sectionId);
    }

    /**
     * Alta de nodo; Idempotency-Key opcional (#413).
     * @param sectionId sección
     * @param professorId X-User-Id que puso el Gateway
     * @param req datos
     * @param idempotencyKey replays a retry; 409 if reused with other data
     * @return el nodo
     */
    @Operation(summary = "Crear un nodo",
            description = "409 node.ai-not-available si ai_roles no vacío (distinto del guardado) y Courses no "
                    + "habilitó la IA de la cohorte; 503 courses.ai-policy-unavailable si Courses no responde.")
    @PostMapping("/sections/{sectionId}/nodes")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public NodeResponse createNode(@PathVariable UUID sectionId,
                                   @AuthenticationPrincipal UUID professorId,
                                   @Valid @RequestBody NodeRequest req,
                                   @Parameter(name = NodeCreationIdempotencyService.HEADER, in = ParameterIn.HEADER,
                                           required = false,
                                           description = "8–128 visible ASCII characters. Same key and body replays "
                                                   + "the original response; a different body or section returns "
                                                   + "409 ROADMAP_IDEMPOTENCY_KEY_CONFLICT.")
                                   @RequestHeader(value = NodeCreationIdempotencyService.HEADER, required = false)
                                   String idempotencyKey) {
        requireOwner(graphService.cohortOfSection(sectionId), professorId);
        if (idempotencyKey == null) {
            return graphService.createNode(sectionId, req, professorId);
        }
        NodeCreationIdempotencyService.validate(idempotencyKey);
        return nodeCreationIdempotency.create(sectionId, req, professorId, idempotencyKey,
                () -> graphService.createNode(sectionId, req, professorId));
    }

    /**
     * Course cloning: copies a challenge node; writes to both cohorts.
     * @param sectionId destination section
     * @param professorId authenticated user from the gateway
     * @param request source cohort, source node and copied node settings
     * @return the created node
     */
    @PostMapping("/sections/{sectionId}/nodes/clone")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public NodeResponse cloneChallengeNode(@PathVariable UUID sectionId,
                                           @AuthenticationPrincipal UUID professorId,
                                           @Valid @RequestBody CloneNodeRequest request) {
        requireOwner(graphService.cohortOfSection(sectionId), professorId);
        requireOwner(request.sourceCourseId(), professorId);
        return graphService.cloneChallengeNode(sectionId, request.sourceCourseId(), request.sourceNodeId(),
                request.node(), professorId);
    }

    /**
     * Edición de nodo. 409 si dejaría el roadmap sin recuperación; un desafío
     * en borrador deja el nodo no disponible.
     * @param nodeId nodo
     * @param professorId X-User-Id que puso el Gateway
     * @param req datos
     * @return el nodo
     */
    @Operation(summary = "Reemplazar un nodo",
            description = "409 node.ai-not-available si ai_roles no vacío (distinto del guardado) y Courses no "
                    + "habilitó la IA de la cohorte; 503 courses.ai-policy-unavailable si Courses no responde.")
    @PutMapping("/nodes/{nodeId}")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public NodeResponse updateNode(@PathVariable UUID nodeId,
                                   @AuthenticationPrincipal UUID professorId,
                                   @Valid @RequestBody NodeRequest req) {
        requireOwner(graphService.cohortOfNode(nodeId), professorId);
        return graphService.updateNode(nodeId, req, professorId);
    }

    /**
     * Excepciones por alumno del nodo; mismo guard que la edición del nodo.
     * @param nodeId nodo
     * @param professorId X-User-Id que puso el Gateway
     * @return las excepciones vivas del nodo
     */
    @GetMapping("/nodes/{nodeId}/student-exceptions")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public List<StudentNodeExceptionDtos.Response> listStudentExceptions(@PathVariable UUID nodeId,
                                                                        @AuthenticationPrincipal UUID professorId) {
        requireOwner(graphService.cohortOfNode(nodeId), professorId);
        return studentExceptions.listOf(nodeId);
    }

    /**
     * @param nodeId nodo
     * @param studentId alumno beneficiado
     * @param professorId X-User-Id que puso el Gateway
     * @param req valores de la excepción
     * @return la excepción; 400 sin valores o fecha no futura, 422 sin matrícula
     */
    @PutMapping("/nodes/{nodeId}/student-exceptions/{studentId}")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public StudentNodeExceptionDtos.Response upsertStudentException(@PathVariable UUID nodeId,
                                                                   @PathVariable UUID studentId,
                                                                   @AuthenticationPrincipal UUID professorId,
                                                                   @Valid @RequestBody
                                                                   StudentNodeExceptionDtos.Request req) {
        UUID courseCohortId = graphService.cohortOfNode(nodeId);
        requireOwner(courseCohortId, professorId);
        return studentExceptions.upsert(courseCohortId, nodeId, studentId, req, professorId);
    }

    /**
     * Quita la excepción de un alumno en el nodo (baja lógica). Idempotente.
     * @param nodeId nodo
     * @param studentId alumno
     * @param professorId X-User-Id que puso el Gateway
     */
    @DeleteMapping("/nodes/{nodeId}/student-exceptions/{studentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public void revokeStudentException(@PathVariable UUID nodeId, @PathVariable UUID studentId,
                                       @AuthenticationPrincipal UUID professorId) {
        requireOwner(graphService.cohortOfNode(nodeId), professorId);
        studentExceptions.revoke(nodeId, studentId, professorId);
    }

    /**
     * Edición parcial de nodo: null no toca el campo (T-01.1, T-01.4). 409 si
     * dejaría el roadmap sin recuperación; un desafío en borrador lo apaga.
     * @param nodeId nodo
     * @param professorId X-User-Id que puso el Gateway
     * @param req cambios
     * @return el nodo
     */
    @Operation(summary = "Editar un nodo",
            description = "409 node.ai-not-available si ai_roles no vacío (distinto del guardado) y Courses no "
                    + "habilitó la IA de la cohorte; 503 courses.ai-policy-unavailable si Courses no responde.")
    @PatchMapping("/nodes/{nodeId}")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public NodeResponse patchNode(@PathVariable UUID nodeId,
                                  @AuthenticationPrincipal UUID professorId,
                                  @Valid @RequestBody NodePatch req) {
        requireOwner(graphService.cohortOfNode(nodeId), professorId);
        return graphService.patchNode(nodeId, req, professorId);
    }

    /**
     * Mueve un nodo al final de otra unidad del mismo roadmap (HU-01, T-01.2).
     * 400 si la unidad es de otro roadmap; 409 si el nombre o el orden no se respetan.
     * @param nodeId nodo que se mueve
     * @param professorId X-User-Id que puso el Gateway
     * @param req unidad destino
     * @return el nodo actualizado
     */
    @PatchMapping("/nodes/{nodeId}/section")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public NodeResponse moveNode(@PathVariable UUID nodeId,
                                 @AuthenticationPrincipal UUID professorId,
                                 @Valid @RequestBody MoveNodeRequest req) {
        requireOwner(graphService.cohortOfNode(nodeId), professorId);
        return graphService.moveNode(nodeId, req.sectionId(), professorId);
    }

    /**
     * Baja lógica de nodo. 409 si es el último nodo de recuperación del roadmap
     * ({@code roadmap.recovery-node-required}).
     * @param nodeId nodo
     * @param professorId X-User-Id que puso el Gateway
     */
    @Operation(summary = "Borrar un nodo",
            description = "Cualquier nodo de recuperación se puede borrar, también el último: la sección no lo recrea "
                    + "sola y, si no queda otro, se cancela su job activo.")
    @DeleteMapping("/nodes/{nodeId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public void deleteNode(@PathVariable UUID nodeId, @AuthenticationPrincipal UUID professorId) {
        UUID courseCohortId = graphService.cohortOfNode(nodeId);
        requireOwner(courseCohortId, professorId);
        requireCourseNotArchived(courseCohortId);
        graphService.deleteNode(nodeId);
    }

    /**
     * Marca un nodo disponible o no (T-01.4, flag manual del profesor).
     * @param nodeId nodo
     * @param professorId X-User-Id que puso el Gateway
     * @param req disponibilidad nueva
     * @return el nodo actualizado
     */
    @PatchMapping("/nodes/{nodeId}/availability")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public NodeResponse updateAvailability(@PathVariable UUID nodeId,
                                     @AuthenticationPrincipal UUID professorId,
                                     @Valid @RequestBody AvailabilityRequest req) {
        requireOwner(graphService.cohortOfNode(nodeId), professorId);
        return graphService.updateAvailability(nodeId, req.available(), professorId);
    }

    /**
     * Marca o desmarca un contenido como lectura obligatoria (HU-11, T-11.1).
     * Cuenta en el gate desde este momento (RF-CFG-06); 409 si no es CONTENIDO.
     * @param nodeId nodo de contenido
     * @param professorId X-User-Id que puso el Gateway
     * @param req valor nuevo
     * @return el estado efectivo, el mismo que ve el próximo gate
     */
    @PatchMapping("/nodes/{nodeId}/mandatory")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public MandatoryResponse updateMandatory(@PathVariable UUID nodeId,
                                             @AuthenticationPrincipal UUID professorId,
                                             @Valid @RequestBody MandatoryRequest req) {
        requireOwner(graphService.cohortOfNode(nodeId), professorId);
        return graphService.updateMandatory(nodeId, req.mandatory(), professorId);
    }

    /**
     * Marca o desmarca que el nodo se apoya en IA. El inicio y el fin de la
     * unidad no llevan la marca: no son desafíos.
     * @param nodeId nodo
     * @param professorId X-User-Id que puso el Gateway
     * @param req valor nuevo
     * @return el nodo actualizado
     */
    @Operation(summary = "Ajustes de IA del nodo",
            description = "409 node.ai-not-available si se enciende uses_ai o se cambia ai_mode y Courses no habilitó "
                    + "la IA de la cohorte; 503 courses.ai-policy-unavailable si Courses no responde (falla "
                    + "cerrado). Apagar o heredar nunca se rechaza.")
    @PatchMapping("/nodes/{nodeId}/ai")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public NodeResponse updateAiSettings(@PathVariable UUID nodeId,
                                         @AuthenticationPrincipal UUID professorId,
                                         @Valid @RequestBody UsesAiRequest req) {
        requireOwner(graphService.cohortOfNode(nodeId), professorId);
        return graphService.updateAiSettings(nodeId, req, professorId);
    }

    /**
     * Permiso efectivo de IA del nodo para autoría (#332), sin evaluar elegibilidad.
     * @param courseId cohorte (Courses, courseCohortId)
     * @param nodeId nodo consultado
     * @param professorId X-User-Id que puso el Gateway
     * @return {@code data.ai_allowed} explícito
     */
    @GetMapping("/courses/{courseId}/nodes/{nodeId}/ai-policy")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Permiso de IA del nodo para autoría",
            description = "La cohorte debe habilitar IA en Courses (ai_enabled) y el nodo estar marcado. "
                    + "404 node.not-found si el nodo no existe o no es de la cohorte. "
                    + "503 courses.ai-policy-unavailable si Courses no responde: nunca concede IA.")
    public NodeAiPolicy aiPolicy(@PathVariable("courseId") UUID courseId,
                                 @PathVariable UUID nodeId,
                                 @AuthenticationPrincipal UUID professorId) {
        requireOwner(courseId, professorId);
        return graphService.aiPolicy(courseId, nodeId);
    }

    /**
     * Guarda los efectos de ítem permitidos en el intento (HU-65, T-41.2).
     * @param nodeId nodo
     * @param professorId X-User-Id que puso el Gateway
     * @param req códigos del catálogo de Motor; vacío = ninguno
     * @return el nodo actualizado
     */
    @Operation(summary = "Efectos de ítem del nodo",
            description = "null hereda, [] apaga los ítems del nodo, una lista no vacía los habilita (reemplaza la de "
                    + "la versión). 409 node.exam-no-items si el nodo es un examen y la lista no es vacía. 400 "
                    + "node.item-effect-invalid si algún código no es ABSORB_FAILURE, XP_MULTIPLIER, "
                    + "COIN_MULTIPLIER, SHIELD, BOOST_XP o BOOST_COINS.")
    @PatchMapping("/nodes/{nodeId}/allowed-item-effects")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public NodeResponse updateItemEffects(@PathVariable UUID nodeId,
                                          @AuthenticationPrincipal UUID professorId,
                                          @Valid @RequestBody ItemEffectsRequest req) {
        requireOwner(graphService.cohortOfNode(nodeId), professorId);
        return graphService.updateItemEffects(nodeId, req.allowedItemEffects(), professorId);
    }

    /**
     * Vincula un nodo a material publicado (HU-04, T-04.2): OWN acepta el
     * material de la cohorte; COURSE exige la sección sincronizada.
     * @param nodeId nodo de contenido
     * @param professorId X-User-Id que puso el Gateway
     * @param req material a vincular; null desvincula
     * @return el nodo actualizado
     */
    @PatchMapping("/nodes/{nodeId}/content")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public NodeResponse updateContent(@PathVariable UUID nodeId,
                                      @AuthenticationPrincipal UUID professorId,
                                      @Valid @RequestBody ContentLinkRequest req) {
        requireOwner(graphService.cohortOfNode(nodeId), professorId);
        return graphService.updateContent(nodeId, req.contentId());
    }

    /**
     * Guarda modo AND/OR y prerrequisitos (HU-13, T-13.1). 400 inexistente,
     * 409 ciclo; en ambos casos no cambia nada.
     * @param nodeId nodo que exige los prerrequisitos
     * @param professorId X-User-Id que puso el Gateway
     * @param req modo y prerrequisitos
     * @return la regla efectiva
     */
    @PatchMapping("/nodes/{nodeId}/rules")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public RulesResponse updateRules(@PathVariable UUID nodeId,
                                     @AuthenticationPrincipal UUID professorId,
                                     @Valid @RequestBody RulesRequest req) {
        requireOwner(graphService.cohortOfNode(nodeId), professorId);
        return graphService.updateRules(nodeId, req, professorId);
    }

    /**
     * Guarda modo AND/OR y requisitos de unidad. 400 si no es otra unidad
     * del roadmap, 409 ciclo; en ambos casos no cambia nada.
     * @param sectionId unidad que exige los requisitos
     * @param professorId X-User-Id que puso el Gateway
     * @param req modo y requisitos
     * @return la regla efectiva
     */
    @PatchMapping("/sections/{sectionId}/rules")
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public SectionRulesResponse updateSectionRules(@PathVariable UUID sectionId,
                                                   @AuthenticationPrincipal UUID professorId,
                                                   @Valid @RequestBody SectionRulesRequest req) {
        requireOwner(graphService.cohortOfSection(sectionId), professorId);
        return graphService.updateSectionRules(sectionId, req);
    }

    /**
     * Log de edición del nodo: autor, fecha, campos cambiados y alumnos
     * afectados (HU-41, CA6, T-41.4). La más reciente primero.
     * @param nodeId nodo consultado
     * @param professorId X-User-Id que puso el Gateway
     * @return las ediciones del nodo
     */
    @GetMapping("/nodes/{nodeId}/edit-log")
    @RequirePermission(value = "roadmap.graph-tools.read", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public List<EditLogEntry> editLog(@PathVariable UUID nodeId,
                                      @AuthenticationPrincipal UUID professorId) {
        requireOwner(graphService.cohortOfNode(nodeId), professorId);
        return editLogService.entries(nodeId);
    }

    /**
     * Alta de una arista de prerrequisito (HU-01, T-01.3).
     * 400 si no es del roadmap o ya existe; 409 si cierra un ciclo.
     * @param nodeId nodo que exige el prerrequisito
     * @param professorId X-User-Id que puso el Gateway
     * @param req prerrequisito
     * @return la arista creada
     */
    @PostMapping("/nodes/{nodeId}/prerequisites")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public PrerequisiteResponse addPrerequisite(@PathVariable UUID nodeId,
                                                @AuthenticationPrincipal UUID professorId,
                                                @Valid @RequestBody PrerequisiteRequest req) {
        requireOwner(graphService.cohortOfNode(nodeId), professorId);
        return graphService.addPrerequisite(nodeId, req.prerequisiteNodeId());
    }

    /**
     * Dueño de la cohorte o ADMIN (T-01.4): 403 al ajeno, 503 sin Courses.
     * @param courseCohortId cohorte
     * @param professorId profesor autenticado
     */
    private void requireOwner(UUID courseCohortId, UUID professorId) {
        CourseOrganizationGuard.requireVisible(ownership, courseCohortId);
        boolean admin = access.isCohortManager();
        if (!admin && !ownership.isOwner(professorId, courseCohortId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "course.not-owner", courseCohortId);
        }
    }

    /** Un curso archivado es inmutable: la baja no puede cambiar su historia.
     * @param courseCohortId cohorte de la solicitud
     */
    private void requireCourseNotArchived(UUID courseCohortId) {
        if (ownership.isArchived(courseCohortId)) {
            throw new ApiException(HttpStatus.CONFLICT, "course.archived", courseCohortId);
        }
    }
}
