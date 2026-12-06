package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.security.PlatformAccess;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.security.RoadmapServiceScopes;
import com.utn.tpi.roadmap.common.security.ServiceIdentity;
import com.utn.tpi.roadmap.services.CourseOrganizationGuard;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.HealthDtos.StudentHealth;
import com.utn.tpi.roadmap.services.RoadmapAuthorizationService;
import com.utn.tpi.roadmap.services.RoadmapRef;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import com.utn.tpi.roadmap.services.StudentHealthService;
import com.utn.tpi.roadmap.services.groups.GroupSelection;
import com.utn.tpi.roadmap.services.groups.GroupSelectionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.UUID;

/** Consulta compuesta, síncrona y de solo lectura de salud del alumno. */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Student health")
public class HealthController {

    /** Permission-based answer to whether the caller is an administrator. */
    private final PlatformAccess access;

    /** Holder of the permission markers enforced by the starter aspect. */
    private final RoadmapAuthorizationService authorization;

    /** Servicio que compone el resumen de salud del alumno. */
    private final StudentHealthService health;

    /** Resolver del roadmap principal de cada cohorte. */
    private final RoadmapResolver roadmaps;

    /** Cliente de Courses para validar la titularidad de la cohorte. */
    private final CohortOwnershipClient ownership;

    /** Valida la matrícula activa del estudiante. */
    private final EnrollmentResolver enrollments;

    /** Selecciona las unidades visibles para la comisión del alumno. */
    private final GroupSelectionService groupSelection;

    /**
     * Salud del alumno autenticado. La cohorte se resuelve al roadmap principal.
     * @param courseId cohorte consultada
     * @param studentId alumno autenticado desde el Gateway
     * @param groupId comisión seleccionada, si el alumno pertenece a varias
     * @return resumen de avance, XP, vidas y racha
     */
    @GetMapping("/courses/{courseId}/students/me/health")
    @RequirePermission(value = "roadmap.student-progress.read", legacyRoles = {"STUDENT"})
    @PreAuthorize(Roles.PERSONS_ONLY)
    @Operation(summary = "Salud del alumno autenticado",
            description = "Resumen para polling: avance, XP/nivel, vidas y racha. Las vidas pueden ser null "
                    + "si Accounting está técnicamente indisponible; la racha se expone siempre (current/max).")
    public StudentHealth myHealth(@PathVariable("courseId") UUID courseId,
                                  @AuthenticationPrincipal UUID studentId,
                                  @RequestParam(name = "group_id", required = false) UUID groupId) {
        CourseOrganizationGuard.requireVisible(ownership, courseId);
        enrollments.requireEnrolled(courseId, studentId);
        RoadmapRef ref = roadmaps.ofCourse(courseId);
        Set<UUID> sections = groupSelection.selectionFor(ref, studentId, groupId)
                .map(GroupSelection::visibleSectionIds).orElse(null);
        return health.healthFor(ref, studentId, sections, true);
    }

    /**
     * Salud de un alumno, disponible para ADMIN, profesor dueño o servicio con scope.
     * @param courseId cohorte consultada
     * @param studentId alumno consultado
     * @param authentication identidad validada por el Gateway
     * @return resumen de avance, XP, vidas y racha
     */
    @GetMapping("/courses/{courseId}/students/{studentId}/health")
    @RequirePermission(value = "roadmap.students-progress.read",
            legacyRoles = {Roles.ADMIN, Roles.COURSE_PROFESSOR}, serviceScopes = RoadmapServiceScopes.HEALTH_READ)
    @Operation(summary = "Salud de un alumno",
            description = "Requiere ADMIN, profesor dueño de la cohorte o servicio con scope "
                    + "roadmap.health.read. La ruta usa el roadmap principal del curso.")
    public StudentHealth studentHealth(@PathVariable("courseId") UUID courseId,
                                       @PathVariable UUID studentId,
                                       Authentication authentication) {
        if (authentication.getPrincipal() instanceof ServiceIdentity) {
            // Un curso de otra organización responde el mismo 404 que uno inexistente.
            RoadmapRef primary = roadmaps.ofCourse(courseId);
            primary.requireRoadmapId();
            return health.healthFor(primary, studentId, null, false);
        }
        CourseOrganizationGuard.requireVisible(ownership, courseId);
        requireViewer(courseId, authentication);
        return health.healthFor(roadmaps.ofCourse(courseId), studentId, null, false);
    }

    private void requireViewer(UUID courseId, Authentication authentication) {
        if (authentication.getPrincipal() instanceof ServiceIdentity) {
            return;
        }
        authorization.requireStudentsProgressRead();
        UUID userId = authentication.getPrincipal() instanceof UUID id ? id : null;
        if (access.isCohortAdmin()) {
            return;
        }
        if (userId == null || !ownership.isOwner(userId, courseId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "course.not-owner", courseId);
        }
    }
}
