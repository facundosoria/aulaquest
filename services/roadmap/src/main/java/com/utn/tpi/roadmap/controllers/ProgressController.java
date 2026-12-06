package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.common.security.RoadmapServiceScopes;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.services.CourseOrganizationGuard;
import com.utn.tpi.roadmap.security.CohortOwnershipGuard;
import com.utn.tpi.roadmap.security.PlatformAccess;
import com.utn.tpi.roadmap.common.security.ServiceIdentity;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.security.StudentViewer;
import com.utn.tpi.roadmap.dtos.ProgressDtos.CohortProgressPage;
import com.utn.tpi.roadmap.dtos.ProgressDtos.ContentRead;
import com.utn.tpi.roadmap.dtos.ProgressDtos.SectionReadingProgressView;
import com.utn.tpi.roadmap.dtos.ProgressDtos.StudentProgress;
import com.utn.tpi.roadmap.dtos.WireNames;
import com.utn.tpi.roadmap.services.NodeProgressService;
import com.utn.tpi.roadmap.services.ProgressService;
import com.utn.tpi.roadmap.services.RoadmapAuthorizationService;
import com.utn.tpi.roadmap.services.RoadmapRef;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import com.utn.tpi.roadmap.services.SectionReadingProgressService;
import com.utn.tpi.roadmap.services.groups.GroupSelection;
import com.utn.tpi.roadmap.services.groups.GroupSelectionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.UUID;

/**
 * Habilitación de desafíos y progreso del estudiante.
 * Por curso se usa el roadmap principal; por {@code /roadmaps/{roadmapId}},
 * el pedido, con los mismos controles sobre su curso (T-17.2).
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Progress")
public class ProgressController {

    /** Tope de {@code size} del progreso agregado de la cohorte (contrato #134). */
    private static final int MAX_COHORT_PAGE_SIZE = 200;

    /** Texto de OpenAPI del progreso del alumno, compartido por las dos rutas. */
    private static final String PROGRESS_DOC = "Cada nodo trae status (locked, enabled, completed) y blockReason: "
            + "not_enrolled, course_archived, prerequisite_pending, unit_prerequisite_pending, no_lives, "
            + "challenge_unavailable, challenge_not_published o node_unavailable; "
            + "null si está habilitado o completado. Coincide con el reason del gate (eligibility), "
            + "salvo node_unavailable y challenge_not_published, que el gate expresa con 403. Con prerequisite_pending trae missing y con "
            + "unit_prerequisite_pending trae unit_missing: lo que le falta de la regla del nodo o de su unidad.";

    /** Texto de OpenAPI del progreso de la cohorte, compartido por las dos rutas. */
    private static final String COHORT_PROGRESS_DOC = "Consumo de servicio (MS + scope roadmap.students-progress.read), "
            + "ADMIN o profesor dueño. Arranque en frío del panel docente: reutiliza el progreso individual por "
            + "alumno.";

    /** Texto de OpenAPI del avance de lectura, compartido por las dos rutas. */
    private static final String READING_DOC = "mandatoryTotal y readCount cuentan solo contenido obligatorio; "
            + "complete es true sin obligatorios (vacuidad) o cuando readCount llega a mandatoryTotal. "
            + "Este avance informa la lectura obligatoria de la unidad; la elegibilidad de cada nodo "
            + "se calcula con sus prerrequisitos explícitos.";

    /** Aviso de las rutas por roadmap en OpenAPI. */
    private static final String BY_ROADMAP_DOC = "Para cualquier roadmap del curso, con los mismos controles que "
            + "la ruta por curso; 404 roadmap.not-found-by-id si no existe. ";

    /** Lógica de progreso. */
    private final ProgressService progressService;

    /** Progreso general del alumno. */
    private final NodeProgressService nodeProgressService;

    /** Avance de lectura obligatoria por sección, mismo cálculo que el gate. */
    private final SectionReadingProgressService readingProgressService;

    /** Comisión con la que el alumno ve su avance (HU-44, T-44.2). */
    private final GroupSelectionService groupSelection;

    /** Ownership compartido de personas sobre la cohorte. */
    private final CohortOwnershipGuard cohortOwnership;

    /** Permission-based viewer classification. */
    private final PlatformAccess access;

    /** Courses client used to verify the organization that owns a cohort. */
    private final CohortOwnershipClient ownership;

    /** Ruta a roadmap: principal del curso o por id (T-17.2). */
    private final RoadmapResolver roadmaps;

    /** Permission check for staff access to another student's progress. */
    private final RoadmapAuthorizationService authorization;

    /**
     * HU-06: el estudiante marca un nodo de contenido como leído.
     * Idempotente (CA2): repetirla devuelve el mismo resultado, sin duplicar.
     * @param nodeId nodo de contenido
     * @param studentId X-User-Id que puso el Gateway
     * @return la lectura registrada
     */
    @PostMapping("/nodes/{nodeId}/read")
    @RequirePermission(value = "roadmap.student-progress.write", legacyRoles = {"STUDENT", "ADMIN"})
    @PreAuthorize(Roles.PERSONS_ONLY)
    public ContentRead markAsRead(@PathVariable UUID nodeId, @AuthenticationPrincipal UUID studentId) {
        return progressService.markAsRead(nodeId, studentId);
    }

    /**
     * Progreso: XP, vidas y cada nodo con su blockReason, igual que el gate.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId alumno consultado
     * @param groupId comisión elegida; opcional si tiene una sola
     * @param authentication identidad que dejó el filtro del Gateway
     * @return el progreso completo
     */
    @GetMapping("/courses/{courseId}/students/{studentId}/progress")
    @Operation(summary = "Progreso del alumno", description = PROGRESS_DOC)
    public StudentProgress progress(@PathVariable("courseId") UUID courseCohortId, @PathVariable UUID studentId,
                                    @RequestParam(name = "group_id", required = false) UUID groupId,
                                    Authentication authentication) {
        CourseOrganizationGuard.requireVisible(ownership, courseCohortId);
        requireProgressPermissionForOtherStudent(authentication, studentId);
        return progressOf(roadmaps.ofCourse(courseCohortId), studentId, groupId, authentication);
    }

    /**
     * Progreso del alumno en un roadmap por id (T-17.2), mismos controles.
     * @param roadmapId roadmap de la URL
     * @param studentId alumno consultado
     * @param groupId comisión elegida; opcional si tiene una sola
     * @param authentication identidad que dejó el filtro del Gateway
     * @return el progreso completo
     */
    @GetMapping("/roadmaps/{roadmapId}/students/{studentId}/progress")
    @Operation(summary = "Progreso del alumno en un roadmap", description = BY_ROADMAP_DOC + PROGRESS_DOC)
    public StudentProgress progressInRoadmap(@PathVariable UUID roadmapId, @PathVariable UUID studentId,
                                             @RequestParam(name = "group_id", required = false) UUID groupId,
                                             Authentication authentication) {
        requireProgressPermissionForOtherStudent(authentication, studentId);
        return progressOf(roadmaps.ofRoadmap(roadmapId), studentId, groupId, authentication);
    }

    private void requireProgressPermissionForOtherStudent(Authentication authentication, UUID studentId) {
        if (StudentViewer.idOf(authentication, access).filter(studentId::equals).isEmpty()) {
            authorization.requireStudentsProgressRead();
        }
    }

    /**
     * Progreso del alumno en el roadmap resuelto.
     * @param ref roadmap que resolvió la ruta
     * @param studentId alumno consultado
     * @param groupId comisión elegida; opcional si tiene una sola
     * @param authentication identidad que dejó el filtro del Gateway
     * @return el progreso completo
     */
    private StudentProgress progressOf(RoadmapRef ref, UUID studentId, UUID groupId,
                                       Authentication authentication) {
        CourseOrganizationGuard.requireVisible(ownership, ref.courseCohortId());
        if (!studentId.equals(authentication.getPrincipal())) {
            cohortOwnership.requireCohortViewer(ref.courseCohortId(), authentication);
        }
        // HU-44 (T-44.2) y T-36.3: comisión y unidades ocultas filtran
        // solo al propio alumno; docente y servicios ven todo el roadmap.
        if (StudentViewer.idOf(authentication, access).filter(studentId::equals).isEmpty()) {
            return nodeProgressService.progressFor(ref, studentId);
        }
        Set<UUID> groupSectionIds = groupSelection.selectionFor(ref, studentId, groupId)
                .map(GroupSelection::visibleSectionIds)
                .orElse(null);
        return nodeProgressService.progressForStudentView(ref, studentId, groupSectionIds);
    }

    /**
     * Progreso paginado de la cohorte (contrato #134): servicio o dueño.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param page página pedida (0-based)
     * @param size tamaño de página (se acota a 200)
     * @param authentication identidad del Gateway
     * @return página de progreso por alumno
     */
    @GetMapping("/courses/{courseId}/progress")
    @RequirePermission(value = "roadmap.cohort-progress.read",
            legacyRoles = {"STUDENT", "ADMIN", "PROFESSOR", "GESTOR"},
            serviceScopes = RoadmapServiceScopes.PROGRESS_READ)
    @Operation(summary = "Progreso de la cohorte (paginado)", description = COHORT_PROGRESS_DOC)
    public CohortProgressPage cohortProgress(@PathVariable(WireNames.COURSE_ID) UUID courseCohortId,
                                             @RequestParam(defaultValue = "0") int page,
                                             @RequestParam(defaultValue = "50") int size,
                                             Authentication authentication) {
        RoadmapRef ref = roadmaps.ofCourse(courseCohortId);
        if (authentication.getPrincipal() instanceof ServiceIdentity) {
            // Un curso de otra organización responde el mismo 404 que uno inexistente.
            ref.requireRoadmapId();
        }
        return cohortProgressOf(ref, page, size, authentication);
    }

    /**
     * Progreso paginado de la cohorte en un roadmap por id (T-17.2).
     * @param roadmapId roadmap de la URL
     * @param page página pedida (0-based)
     * @param size tamaño de página (se acota a 200)
     * @param authentication identidad del Gateway
     * @return página de progreso por alumno
     */
    @GetMapping("/roadmaps/{roadmapId}/progress")
    @RequirePermission(value = "roadmap.cohort-progress.read",
            legacyRoles = {"STUDENT", "ADMIN", "PROFESSOR", "GESTOR"},
            serviceScopes = RoadmapServiceScopes.PROGRESS_READ)
    @Operation(summary = "Progreso de la cohorte en un roadmap (paginado)",
            description = BY_ROADMAP_DOC + COHORT_PROGRESS_DOC)
    public CohortProgressPage cohortProgressInRoadmap(@PathVariable UUID roadmapId,
                                                      @RequestParam(defaultValue = "0") int page,
                                                      @RequestParam(defaultValue = "50") int size,
                                                      Authentication authentication) {
        return cohortProgressOf(roadmaps.ofRoadmap(roadmapId), page, size, authentication);
    }

    /**
     * Página de progreso del roadmap, autorizada contra su curso.
     * @param ref roadmap que resolvió la ruta
     * @param page página pedida (0-based)
     * @param size tamaño de página (se acota a 200)
     * @param authentication identidad del Gateway
     * @return página de progreso por alumno
     */
    private CohortProgressPage cohortProgressOf(RoadmapRef ref, int page, int size, Authentication authentication) {
        CourseOrganizationGuard.requireVisible(ownership, ref.courseCohortId());
        cohortOwnership.requireCohortViewer(ref.courseCohortId(), authentication);
        return nodeProgressService.cohortProgress(ref,
                PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), MAX_COHORT_PAGE_SIZE)));
    }

    /**

     * HU-19 (T-19.1): avance de lectura obligatoria de una sección para el alumno
     * autenticado, reutilizando el mismo cálculo que usa el gate (HU-15).
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param sectionId sección consultada
     * @param studentId X-User-Id que puso el Gateway
     * @return obligatorios leídos y total de la sección
     */
    @GetMapping("/courses/{courseId}/sections/{sectionId}/reading-progress")
    @Operation(summary = "Avance de lectura de la unidad", description = READING_DOC)
    @RequirePermission(value = "roadmap.student-progress.read", legacyRoles = {Roles.STUDENT})
    @PreAuthorize(Roles.PERSONS_ONLY)
    public SectionReadingProgressView readingProgress(@PathVariable("courseId") UUID courseCohortId,
                                                       @PathVariable UUID sectionId,
                                                       @AuthenticationPrincipal UUID studentId) {
        return readingProgressOf(roadmaps.ofCourse(courseCohortId), sectionId, studentId);
    }

    /**
     * Avance de lectura de una sección de un roadmap por id (T-17.2); 404 si
     * la sección no es de ese roadmap.
     * @param roadmapId roadmap de la URL
     * @param sectionId sección consultada
     * @param studentId X-User-Id que puso el Gateway
     * @return obligatorios leídos y total de la sección
     */
    @GetMapping("/roadmaps/{roadmapId}/sections/{sectionId}/reading-progress")
    @Operation(summary = "Avance de lectura de la unidad de un roadmap", description = BY_ROADMAP_DOC + READING_DOC)
    @RequirePermission(value = "roadmap.student-progress.read", legacyRoles = {Roles.STUDENT})
    @PreAuthorize(Roles.PERSONS_ONLY)
    public SectionReadingProgressView readingProgressInRoadmap(@PathVariable UUID roadmapId,
                                                               @PathVariable UUID sectionId,
                                                               @AuthenticationPrincipal UUID studentId) {
        return readingProgressOf(roadmaps.ofRoadmap(roadmapId), sectionId, studentId);
    }

    /**
     * Avance de lectura de una sección del roadmap resuelto.
     * @param ref roadmap que resolvió la ruta
     * @param sectionId sección consultada
     * @param studentId alumno autenticado
     * @return obligatorios leídos y total de la sección
     */
    private SectionReadingProgressView readingProgressOf(RoadmapRef ref, UUID sectionId, UUID studentId) {
        return SectionReadingProgressView.from(ref.roadmapId(), sectionId,
                readingProgressService.progressForStudent(ref, sectionId, studentId));
    }
}
