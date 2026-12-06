package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.security.PlatformAccess;
import com.utn.tpi.roadmap.security.StudentViewer;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.RoadmapManagementDtos.CourseSettingsRequest;
import com.utn.tpi.roadmap.dtos.RoadmapManagementDtos.CourseSettingsResponse;
import com.utn.tpi.roadmap.dtos.RoadmapManagementDtos.RoadmapClone;
import com.utn.tpi.roadmap.dtos.RoadmapManagementDtos.RoadmapCloneRequest;
import com.utn.tpi.roadmap.dtos.RoadmapManagementDtos.RoadmapCreateRequest;
import com.utn.tpi.roadmap.dtos.RoadmapManagementDtos.RoadmapGroupsRequest;
import com.utn.tpi.roadmap.dtos.RoadmapManagementDtos.RoadmapPatch;
import com.utn.tpi.roadmap.dtos.RoadmapManagementDtos.RoadmapSummary;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import com.utn.tpi.roadmap.services.RoadmapCloner;
import com.utn.tpi.roadmap.services.RoadmapManagementService;
import com.utn.tpi.roadmap.services.RoadmapRef;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Gestión de los roadmaps de un curso (HU-57, DEC-017): habilitar varios,
 * listarlos, crearlos, editarlos y archivarlos. ADMIN, GESTOR o el profesor
 * dueño del curso (mismo control que el editor del grafo); el resto recibe
 * 403. Las rutas por roadmap autorizan contra el curso de ese roadmap (T-17.2).
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Roadmap management")
@SuppressWarnings("PMD.AvoidDuplicateLiterals")
public class RoadmapManagementController {

    /** Variable de ruta del curso (Courses, courseCohortId). */
    private static final String COURSE_ID = "courseId";

    /** Staff or administrator access. */
    private final PlatformAccess access;

    /** Lógica de la gestión. */
    private final RoadmapManagementService management;

    /** Dueño de la cohorte (Courses/Tema 02). */
    private final CohortOwnershipClient ownership;

    /** Ruta a roadmap por id (T-17.2). */
    private final RoadmapResolver roadmaps;

    /** Clonado de roadmaps (T-71.1). */
    private final RoadmapCloner cloner;

    /** Matrícula del alumno que pide la lista (T-61.2). */
    private final EnrollmentResolver enrollments;

    /**
     * Ajustes del curso, para mostrar el interruptor de varios roadmaps (T-57.1).
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param professorId X-User-Id que puso el Gateway
     * @return los ajustes vigentes; apagado si nunca se guardaron
     */
    @GetMapping("/courses/{courseId}/settings")
    @RequirePermission(value = "roadmap.graph-tools.read", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Ajustes del curso (lectura)",
            description = "multiple_roadmaps_allowed vigente; false si el curso nunca lo guardó (HU-57).")
    public CourseSettingsResponse settings(@PathVariable(COURSE_ID) UUID courseCohortId,
                                           @AuthenticationPrincipal UUID professorId) {
        requireOwner(courseCohortId, professorId);
        return management.settingsOf(courseCohortId);
    }

    /**
     * Habilita o no varios roadmaps en el curso (T-57.1). Apagarlo no toca los
     * ya creados: solo frena crear nuevos.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param professorId X-User-Id que puso el Gateway
     * @param req ajustes
     * @return los ajustes vigentes
     */
    @PutMapping("/courses/{courseId}/settings")
    @RequirePermission(value = "roadmap.course-roadmaps.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Ajustes del curso",
            description = "multiple_roadmaps_allowed habilita crear más de un roadmap (HU-57). "
                    + "409 course.archived si el curso está archivado.")
    public CourseSettingsResponse updateSettings(@PathVariable(COURSE_ID) UUID courseCohortId,
                                                 @AuthenticationPrincipal UUID professorId,
                                                 @Valid @RequestBody CourseSettingsRequest req) {
        requireOwner(courseCohortId, professorId);
        return management.updateSettings(courseCohortId, req.multipleRoadmapsAllowed());
    }

    /**
     * Roadmaps vigentes del curso, el principal primero. El alumno matriculado
     * ve solo los de sus comisiones o los marcados para todos (T-61.2).
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param userId X-User-Id que puso el Gateway
     * @return los roadmaps; vacío si el curso no tiene
     */
    @GetMapping("/courses/{courseId}/roadmaps")
    @RequirePermission(value = "roadmap.course-roadmaps.read", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"})
    @Operation(summary = "Roadmaps del curso",
            description = "Vigentes, el principal primero. Los archivados no aparecen (HU-57). El alumno "
                    + "matriculado recibe solo los de sus comisiones o los marcados para todos (HU-61); "
                    + "403 student.not-enrolled si no está matriculado; 503 si Courses no responde.")
    public List<RoadmapSummary> list(@PathVariable(COURSE_ID) UUID courseCohortId,
                                     @AuthenticationPrincipal UUID userId) {
        com.utn.tpi.roadmap.services.CourseOrganizationGuard.requireVisible(ownership, courseCohortId);
        Optional<UUID> student = StudentViewer.idOf(SecurityContextHolder.getContext().getAuthentication(), access);
        if (student.isPresent()) {
            enrollments.requireEnrolled(courseCohortId, student.get());
            return management.visibleTo(courseCohortId, student.get());
        }
        requireOwner(courseCohortId, userId);
        return management.list(courseCohortId);
    }

    /**
     * Alta de un roadmap. El primero del curso queda principal.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param professorId X-User-Id que puso el Gateway
     * @param req nombre
     * @return el roadmap creado
     */
    @PostMapping("/courses/{courseId}/roadmaps")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(value = "roadmap.course-roadmaps.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Crear roadmap",
            description = "409 roadmap.multiple-not-allowed si el curso ya tiene uno y no habilitó varios; "
                    + "409 roadmap.name-taken si el nombre ya se usa (sin distinguir mayúsculas); "
                    + "409 course.archived si el curso está archivado. section_source acepta COURSE (por defecto) "
                    + "o OWN para que el sync de Courses no modifique sus unidades.")
    public RoadmapSummary create(@PathVariable(COURSE_ID) UUID courseCohortId,
                                 @AuthenticationPrincipal UUID professorId,
                                 @Valid @RequestBody RoadmapCreateRequest req) {
        requireOwner(courseCohortId, professorId);
        return management.create(courseCohortId, req.name(), req.sectionSource());
    }

    /**
     * Edición parcial de un roadmap (T-57.2): nombre, principal y modo de XP.
     * @param roadmapId roadmap
     * @param professorId X-User-Id que puso el Gateway
     * @param patch cambios; lo que viene null no cambia
     * @return el roadmap editado
     */
    @PatchMapping("/roadmaps/{roadmapId}")
    @RequirePermission(value = "roadmap.course-roadmaps.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Editar roadmap",
            description = "name renombra (409 roadmap.name-taken si ya se usa); is_primary: true lo hace "
                    + "principal y el anterior deja de serlo (false = 400); progress_scope elige el modo "
                    + "de XP (T-17.3); ranking_order elige el criterio de orden del ranking (XP o SCORE, T-45.11); "
                    + "section_source cambia entre COURSE y OWN; is_hidden oculta/muestra el roadmap a los alumnos "
                    + "(409 roadmap.primary-hidden si es el principal). 400 roadmap.primary-own si el principal pasa a OWN; "
                    + "404 si no existe o está archivado; 409 course.archived.")
    public RoadmapSummary update(@PathVariable UUID roadmapId,
                                 @AuthenticationPrincipal UUID professorId,
                                 @Valid @RequestBody RoadmapPatch patch) {
        RoadmapRef ref = roadmaps.ofRoadmap(roadmapId);
        requireOwner(ref.courseCohortId(), professorId);
        return management.update(ref, patch);
    }

    /**
     * Comisiones que ven un roadmap, o todos los alumnos del curso (T-61.1).
     * Reemplaza la asignación entera: sirve para asignar y para quitar.
     * @param roadmapId roadmap
     * @param professorId X-User-Id que puso el Gateway
     * @param req para todos, o las comisiones
     * @return el roadmap con su asignación nueva
     */
    @PutMapping("/roadmaps/{roadmapId}/groups")
    @RequirePermission(value = "roadmap.course-roadmaps.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @ApiResponses({
        @ApiResponse(responseCode = "409", description = "roadmap.group-uncovered: grupos que quedarían sin roadmap"),
        @ApiResponse(responseCode = "503", description = "Courses no responde", content = @io.swagger.v3.oas.annotations.media.Content)
    })
    @Operation(summary = "Comisiones del roadmap",
            description = "all: true lo ven todos los alumnos del curso; si no, solo las comisiones de group_ids "
                    + "(al menos una: 400 roadmap.groups-required). 400 roadmap.group-unknown si una comisión no "
                    + "existe en el curso según Courses; 503 si Courses no responde. 404 si el roadmap no existe "
                    + "o está archivado; 409 course.archived.")
    public RoadmapSummary assignGroups(@PathVariable UUID roadmapId,
                                       @AuthenticationPrincipal UUID professorId,
                                       @Valid @RequestBody RoadmapGroupsRequest req) {
        RoadmapRef ref = roadmaps.ofRoadmap(roadmapId);
        requireOwner(ref.courseCohortId(), professorId);
        return management.assignGroups(ref, req.all(), req.groupIds());
    }

    /**
     * Archiva un roadmap (T-57.2): deja de verse y el progreso se conserva
     * (DEC-005). El principal no se archiva.
     * @param roadmapId roadmap
     * @param professorId X-User-Id que puso el Gateway
     */
    @PostMapping("/roadmaps/{roadmapId}/archive")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission(value = "roadmap.course-roadmaps.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @ApiResponses({
        @ApiResponse(responseCode = "409", description = "roadmap.group-uncovered: grupos que quedarían sin roadmap"),
        @ApiResponse(responseCode = "503", description = "Courses no responde", content = @io.swagger.v3.oas.annotations.media.Content)
    })
    @Operation(summary = "Archivar roadmap",
            description = "Baja lógica: el roadmap, sus unidades y nodos dejan de verse; XP, completados, "
                    + "lecturas y desbloqueos se conservan. 409 roadmap.primary-archive si es el principal; "
                    + "404 si no existe o ya está archivado; 409 course.archived.")
    public void archive(@PathVariable UUID roadmapId, @AuthenticationPrincipal UUID professorId) {
        RoadmapRef ref = roadmaps.ofRoadmap(roadmapId);
        requireOwner(ref.courseCohortId(), professorId);
        management.archive(ref);
    }

    /**
     * Clona un roadmap con sus restricciones a un curso (T-71.2). El profesor
     * tiene que ser dueño de los dos cursos, el del original y el destino.
     * @param roadmapId roadmap original
     * @param professorId X-User-Id que puso el Gateway
     * @param req curso destino y nombre de la copia
     * @return la copia y lo que quedó sin ancla a Courses
     */
    @PostMapping("/roadmaps/{roadmapId}/clone")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(value = "roadmap.course-roadmaps.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Clonar roadmap",
            description = "Copia unidades, nodos, requisitos y árbol de reglas con ids nuevos, sin progreso "
                    + "(HU-71). Hereda progress_scope y section_source salvo que se indique section_source; "
                    + "es principal solo si el destino no tenía roadmaps. "
                    + "Mismo curso: conserva las anclas a Courses; otro curso: las deja en null y las lista en "
                    + "unlinked. 400 roadmap.clone-group-unsupported con target_group_id; 403 course.not-owner "
                    + "si no es dueño de los dos cursos; 404 roadmap.not-found-by-id; 409 roadmap.name-taken, "
                    + "roadmap.multiple-not-allowed o course.archived en el destino.")
    public RoadmapClone cloneRoadmap(@PathVariable UUID roadmapId,
                                     @AuthenticationPrincipal UUID professorId,
                                     @Valid @RequestBody RoadmapCloneRequest req) {
        if (req.targetGroupId() != null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "roadmap.clone-group-unsupported", req.targetGroupId());
        }
        RoadmapRef ref = roadmaps.ofRoadmap(roadmapId);
        requireOwner(ref.courseCohortId(), professorId);
        if (!req.targetCourseId().equals(ref.courseCohortId())) {
            requireOwner(req.targetCourseId(), professorId);
        }
        return cloner.cloneRoadmap(ref, req.targetCourseId(), req.name(), req.sectionSource(), professorId);
    }

    /**
     * Dueño de la cohorte, ADMIN o GESTOR (T-01.4): 403 al ajeno, 503 sin Courses.
     * @param courseCohortId cohorte
     * @param professorId profesor autenticado
     */
    private void requireOwner(UUID courseCohortId, UUID professorId) {
        com.utn.tpi.roadmap.services.CourseOrganizationGuard.requireVisible(ownership, courseCohortId);
        boolean admin = access.isCohortManager();
        if (!admin && !ownership.isOwner(professorId, courseCohortId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "course.not-owner", courseCohortId);
        }
    }
}
