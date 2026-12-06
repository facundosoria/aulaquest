package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.security.PlatformAccess;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GroupProgressDtos.GroupProgressView;
import com.utn.tpi.roadmap.services.groups.GroupProgressService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Avance de una comisión para el profesor (HU-45, T-45.2). El avance del
 * propio alumno por comisión va por los endpoints de recorrido y progreso
 * (T-44.2); este es solo para el profesor dueño y ADMIN.
 */
@SuppressWarnings("PMD.CommentSize")
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Avance por comisión")
public class GroupProgressController {

    /** Staff or administrator access. */
    private final PlatformAccess access;

    /** Armado del avance. */
    private final GroupProgressService groupProgress;

    /** Dueño de la cohorte (Courses). */
    private final CohortOwnershipClient ownership;

    /**
     * Avance de los alumnos de la comisión elegida.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param groupId comisión elegida
     * @param page página pedida (0-based)
     * @param size filas por página; sin él, el roster completo
     * @param userId usuario autenticado
     * @param authentication identidad y roles del Gateway
     * @return la página pedida o el roster completo
     */
    @GetMapping("/courses/{courseId}/groups/{groupId}/progress")
    @RequirePermission(value = "roadmap.students-progress.read", legacyRoles = {"ADMIN", "PROFESSOR"})
    @Operation(summary = "Avance de los alumnos de una comisión",
            description = "Para el profesor dueño de la cohorte y ADMIN. Cada fila trae la XP de la cohorte "
                    + "(la misma en todas las comisiones del alumno) y los nodos disponibles superados sobre "
                    + "los que el alumno ve en esa comisión. El ranking no usa este filtro: es siempre de "
                    + "la cohorte. Siempre devuelve una página y los totales: sin size son 20 filas por página "
                    + "(máximo 200). total_students y los agregados average_progress, average_xp y "
                    + "students_without_progress son de toda la comisión, no de la página.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Avance de la comisión"),
        @ApiResponse(responseCode = "401", description = "Falta identidad autenticada", content = @Content),
        @ApiResponse(responseCode = "403", description = "Alumno, o profesor que no es dueño de la cohorte",
                content = @Content),
        @ApiResponse(responseCode = "404", description = "La cohorte no tiene roadmap o la comisión no es suya",
                content = @Content),
        @ApiResponse(responseCode = "503", description = "Courses no informó las comisiones", content = @Content)
    })
    public GroupProgressView progress(@PathVariable("courseId") UUID courseCohortId,
                                      @PathVariable UUID groupId,
                                      @RequestParam(name = "page", required = false) Integer page,
                                      @RequestParam(name = "size", required = false) Integer size,
                                      @AuthenticationPrincipal UUID userId,
                                      Authentication authentication) {
        com.utn.tpi.roadmap.services.CourseOrganizationGuard.requireVisible(ownership, courseCohortId);
        boolean admin = access.isCohortAdmin();
        if (!admin && !ownership.isOwner(userId, courseCohortId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "course.not-owner", courseCohortId);
        }
        int currentPage = validatePaging(page, size);
        int pageSize = size == null ? GroupProgressService.DEFAULT_PAGE_SIZE : size;
        return groupProgress.progressOf(courseCohortId, groupId, currentPage, pageSize);
    }

    /**
     * Valida la paginación opcional antes de armar el avance. Sin {@code size}
     * se usa {@link GroupProgressService#DEFAULT_PAGE_SIZE}; {@code page} sin {@code size} es válido.
     * @param page página pedida, o null si no vino
     * @param size filas por página, o null si no vino
     * @return la página efectiva (0 si no vino)
     */
    private static int validatePaging(Integer page, Integer size) {
        if (page != null && page < 0) {
            throw invalidPaging("page", page);
        }
        if (size != null && (size < 1 || size > GroupProgressService.MAX_PAGE_SIZE)) {
            throw invalidPaging("size", size);
        }
        return page == null ? 0 : page;
    }

    private static ApiException invalidPaging(String parameter, Integer value) {
        return new ApiException(HttpStatus.BAD_REQUEST, "group.progress-invalid", parameter, value);
    }
}
