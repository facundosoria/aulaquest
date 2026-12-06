package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.security.PlatformAccess;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.BadgeDtos.BadgeHiddenRequest;
import com.utn.tpi.roadmap.dtos.BadgeDtos.BadgeRequest;
import com.utn.tpi.roadmap.dtos.BadgeDtos.BadgeStat;
import com.utn.tpi.roadmap.dtos.BadgeDtos.BadgeResponse;
import com.utn.tpi.roadmap.services.BadgeCatalogService;
import com.utn.tpi.roadmap.services.BadgeStatsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Catálogo de insignias del curso (HU-20, T-20.2). ADMIN o GESTOR en cualquier
 * cohorte; el profesor, solo en la propia. La misma regla para ver y escribir.
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Badge catalog")
public class BadgeCatalogController {
    /** Nombre del parámetro de ruta de la cohorte, compartido por los endpoints. */
    private static final String COURSE_ID = "courseId";

    /** Permiso para ver el catálogo de insignias. */
    private static final String BADGES_READ = "roadmap.badges.read";

    /** Permiso para crear, editar y apagar insignias. */
    private static final String BADGES_WRITE = "roadmap.badges.write";

    /** Staff or administrator access. */
    private final PlatformAccess access;

    /** Reglas del catálogo. */
    private final BadgeCatalogService catalog;

    /** Estadísticas de insignias. */
    private final BadgeStatsService badgeStats;

    /** Dueño de la cohorte (Courses). */
    private final CohortOwnershipClient ownership;

    /**
     * Insignias del sistema y del curso.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param professorId X-User-Id que puso el Gateway
     * @return el catálogo, por nombre
     */
    @GetMapping("/courses/{courseId}/badges")
    @RequirePermission(value = BADGES_READ,
            legacyRoles = {Roles.ADMIN, Roles.GESTOR, Roles.COURSE_PROFESSOR})
    @Operation(summary = "Catálogo de insignias del curso",
            description = "Las del sistema (origin SYSTEM, fijas) más las del profesor de la cohorte.")
    public List<BadgeResponse> list(@PathVariable(COURSE_ID) UUID courseCohortId,
                                    @AuthenticationPrincipal UUID professorId) {
        requireOwner(courseCohortId, professorId);
        return catalog.list(courseCohortId);
    }

    /**
     * Cuántos alumnos ganaron cada insignia del curso.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param professorId X-User-Id que puso el Gateway
     * @return por insignia, alumnos que la ganaron y total de activos
     */
    @GetMapping("/courses/{courseId}/badges/stats")
    @RequirePermission(value = BADGES_READ,
            legacyRoles = {Roles.ADMIN, Roles.GESTOR, Roles.COURSE_PROFESSOR})
    @Operation(summary = "Estadísticas de las insignias del curso",
            description = "Por insignia: alumnos que la ganaron y alumnos activos del curso. "
                    + "403 si no es dueño del curso.")
    public List<BadgeStat> stats(@PathVariable(COURSE_ID) UUID courseCohortId,
                                 @AuthenticationPrincipal UUID professorId) {
        requireOwner(courseCohortId, professorId);
        return badgeStats.stats(courseCohortId);
    }

    /**
     * Alta de una insignia del profesor.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param professorId X-User-Id que puso el Gateway
     * @param req datos
     * @return la insignia creada
     */
    @PostMapping("/courses/{courseId}/badges")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(value = BADGES_WRITE,
            legacyRoles = {Roles.ADMIN, Roles.GESTOR, Roles.COURSE_PROFESSOR})
    @Operation(summary = "Crear una insignia del curso",
            description = "400 si el criterio o el ícono no son del catálogo o falta el valor o el nodo; "
                    + "403 si no es dueño del curso; 409 si el nombre ya existe en el curso.")
    public BadgeResponse create(@PathVariable(COURSE_ID) UUID courseCohortId,
                                @AuthenticationPrincipal UUID professorId,
                                @Valid @RequestBody BadgeRequest req) {
        requireOwner(courseCohortId, professorId);
        return catalog.create(courseCohortId, req);
    }

    /**
     * Edición de una insignia del profesor.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param badgeId insignia
     * @param professorId X-User-Id que puso el Gateway
     * @param req datos
     * @return la insignia editada
     */
    @PutMapping("/courses/{courseId}/badges/{badgeId}")
    @RequirePermission(value = BADGES_WRITE,
            legacyRoles = {Roles.ADMIN, Roles.GESTOR, Roles.COURSE_PROFESSOR})
    @Operation(summary = "Editar una insignia del curso",
            description = "Las del sistema son fijas (403). Mismas validaciones que el alta. "
                    + "Si la regla cambia y alguien ya ganó la insignia, o cambia su nodo, la respuesta "
                    + "trae una insignia nueva con otro id y la anterior queda dada de baja: usar el id "
                    + "de la respuesta en los PUT y DELETE siguientes.")
    public BadgeResponse update(@PathVariable(COURSE_ID) UUID courseCohortId,
                                @PathVariable UUID badgeId,
                                @AuthenticationPrincipal UUID professorId,
                                @Valid @RequestBody BadgeRequest req) {
        requireOwner(courseCohortId, professorId);
        return catalog.update(courseCohortId, badgeId, req);
    }

    /**
     * Apaga una insignia del sistema en el curso, o la vuelve a activar.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param badgeId insignia del sistema
     * @param professorId X-User-Id que puso el Gateway
     * @param req si se apaga o se vuelve a activar
     * @return la insignia con su estado
     */
    @PutMapping("/courses/{courseId}/badges/{badgeId}/hidden")
    @RequirePermission(value = BADGES_WRITE,
            legacyRoles = {Roles.ADMIN, Roles.GESTOR, Roles.COURSE_PROFESSOR})
    @Operation(summary = "Apagar o reactivar una insignia del sistema en el curso",
            description = "Apagada deja de otorgarse y de verse entre las pendientes de los alumnos; lo ya "
                    + "otorgado se conserva. Idempotente. 400 si la insignia es del curso "
                    + "(badge.not-system: se da de baja); 403 si no es dueño del curso; 404 si no existe.")
    public BadgeResponse changeVisibility(@PathVariable(COURSE_ID) UUID courseCohortId,
                                          @PathVariable UUID badgeId,
                                          @AuthenticationPrincipal UUID professorId,
                                          @Valid @RequestBody BadgeHiddenRequest req) {
        requireOwner(courseCohortId, professorId);
        try {
            return catalog.changeVisibility(courseCohortId, badgeId, req.hidden());
        } catch (DataIntegrityViolationException raced) {
            // Otro pedido la apagó a la vez: ya está apagada, como promete el endpoint.
            return catalog.changeVisibility(courseCohortId, badgeId, req.hidden());
        }
    }

    /**
     * Baja lógica de una insignia del profesor (HU-20, T-30.2, DEC-005).
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param badgeId insignia
     * @param professorId X-User-Id que puso el Gateway
     */
    @DeleteMapping("/courses/{courseId}/badges/{badgeId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission(value = BADGES_WRITE,
            legacyRoles = {Roles.ADMIN, Roles.GESTOR, Roles.COURSE_PROFESSOR})
    @Operation(summary = "Dar de baja una insignia del curso",
            description = "Baja lógica: deja de otorgarse, pero las ya otorgadas se conservan. "
                    + "403 si la insignia es del sistema (badge.system-readonly) o el profesor no es "
                    + "dueño del curso (course.not-owner); 404 si la insignia no existe o no es de "
                    + "este curso (badge.not-found).")
    public void deleteBadge(@PathVariable(COURSE_ID) UUID courseCohortId,
                            @PathVariable UUID badgeId,
                            @AuthenticationPrincipal UUID professorId) {
        requireOwner(courseCohortId, professorId);
        catalog.delete(courseCohortId, badgeId);
    }

    /**
     * Dueño de la cohorte, ADMIN o GESTOR: 403 al ajeno, 503 sin Courses.
     * @param courseCohortId cohorte
     * @param professorId profesor autenticado
     */
    private void requireOwner(UUID courseCohortId, UUID professorId) {
        com.utn.tpi.roadmap.services.CourseOrganizationGuard.requireVisible(ownership, courseCohortId);
        boolean staff = access.isCohortManager();
        if (!staff && !ownership.isOwner(professorId, courseCohortId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "course.not-owner", courseCohortId);
        }
    }
}
