package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.security.PlatformAccess;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.LevelDtos.StudentLevel;
import com.utn.tpi.roadmap.services.LevelService;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import com.utn.tpi.roadmap.services.XpScope;
import com.utn.tpi.roadmap.services.XpScopeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Consulta de nivel del alumno en el curso (HU-38) o en un roadmap (T-17.3):
 * por roadmap, con los mismos controles sobre su curso y el XP de su ámbito.
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
@Tag(name = "Level")
public class LevelController {

    /** Staff or administrator access. */
    private final PlatformAccess access;

    /** Servicio de cálculo de nivel. */
    private final LevelService levelService;

    /** Dueño de la cohorte (Courses). */
    private final CohortOwnershipClient ownership;

    /** Ruta a roadmap por id (T-17.2). */
    private final RoadmapResolver roadmaps;

    /** Ámbito del XP del roadmap (T-17.3). */
    private final XpScopeService xpScopes;

    /**
     * Nivel del alumno autenticado en el curso y distancia al siguiente nivel.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId alumno autenticado
     * @return nivel actual del alumno y distancia al siguiente
     */
    @GetMapping("/courses/{courseId}/students/me/level")
    @RequirePermission(value = "roadmap.student-progress.read", legacyRoles = {"STUDENT"})
    @PreAuthorize(Roles.PERSONS_ONLY)
    @Operation(summary = "Nivel del alumno autenticado en el curso",
            description = "Devuelve el nivel actual según la curva PAR-09, el XP acumulado en el curso, "
                    + "y el XP necesario para el siguiente nivel (o null si alcanzó el nivel máximo).")
    public StudentLevel myLevel(@PathVariable("courseId") UUID courseCohortId,
                                @AuthenticationPrincipal UUID studentId) {
        return levelService.levelIn(xpScopes.scopeOf(roadmaps.ofCourse(courseCohortId)), studentId);
    }

    /**
     * Nivel de un alumno específico en el curso. Requiere rol ADMIN o ser
     * profesor dueño de la cohorte.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId alumno consultado
     * @param professorId usuario autenticado
     * @return nivel actual del alumno y distancia al siguiente
     */
    @GetMapping("/courses/{courseId}/students/{studentId}/level")
    @RequirePermission(value = "roadmap.students-progress.read", legacyRoles = {"ADMIN", "PROFESSOR"})
    @Operation(summary = "Nivel de un alumno en el curso",
            description = "Devuelve el nivel actual de un alumno específico en el curso. Requiere rol ADMIN "
                    + "o ser profesor dueño de la cohorte.")
    public StudentLevel studentLevel(@PathVariable("courseId") UUID courseCohortId,
                                     @PathVariable UUID studentId,
                                     @AuthenticationPrincipal UUID professorId) {
        requireOwner(courseCohortId, professorId);
        return levelService.levelOf(courseCohortId, studentId);
    }

    /**
     * Nivel del alumno autenticado en un roadmap (T-17.3): con el XP del curso
     * si el roadmap es COURSE, o con el suyo si es ROADMAP.
     * @param roadmapId roadmap de la URL
     * @param studentId alumno autenticado
     * @return nivel actual del alumno y distancia al siguiente
     */
    @GetMapping("/roadmaps/{roadmapId}/students/me/level")
    @RequirePermission(value = "roadmap.student-progress.read", legacyRoles = {"STUDENT"})
    @PreAuthorize(Roles.PERSONS_ONLY)
    @Operation(summary = "Nivel del alumno autenticado en un roadmap",
            description = "Igual que la ruta por curso. Si el roadmap está en modo ROADMAP usa su XP propio; "
                    + "si no, el del curso. 404 roadmap.not-found-by-id si no existe.")
    public StudentLevel myLevelInRoadmap(@PathVariable UUID roadmapId, @AuthenticationPrincipal UUID studentId) {
        return levelService.levelIn(scopeOf(roadmapId), studentId);
    }

    /**
     * Nivel de un alumno en un roadmap (T-17.3): ADMIN o profesor dueño del
     * curso del roadmap.
     * @param roadmapId roadmap de la URL
     * @param studentId alumno consultado
     * @param professorId usuario autenticado
     * @return nivel actual del alumno y distancia al siguiente
     */
    @GetMapping("/roadmaps/{roadmapId}/students/{studentId}/level")
    @RequirePermission(value = "roadmap.students-progress.read", legacyRoles = {"ADMIN", "PROFESSOR"})
    @Operation(summary = "Nivel de un alumno en un roadmap",
            description = "Igual que la ruta por curso, autorizada contra el curso del roadmap. Si el roadmap "
                    + "está en modo ROADMAP usa su XP propio. 404 roadmap.not-found-by-id si no existe.")
    public StudentLevel studentLevelInRoadmap(@PathVariable UUID roadmapId, @PathVariable UUID studentId,
                                              @AuthenticationPrincipal UUID professorId) {
        XpScope scope = scopeOf(roadmapId);
        requireOwner(scope.courseCohortId(), professorId);
        return levelService.levelIn(scope, studentId);
    }

    private XpScope scopeOf(UUID roadmapId) {
        return xpScopes.scopeOf(roadmaps.ofRoadmap(roadmapId));
    }

    /**
     * Valida que el usuario sea ADMIN o profesor dueño de la cohorte.
     * @param courseCohortId cohorte consultada
     * @param professorId profesor autenticado
     */
    private void requireOwner(UUID courseCohortId, UUID professorId) {
        com.utn.tpi.roadmap.services.CourseOrganizationGuard.requireVisible(ownership, courseCohortId);
        boolean admin = access.isCohortAdmin();
        if (!admin && !ownership.isOwner(professorId, courseCohortId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "course.not-owner", courseCohortId);
        }
    }
}
