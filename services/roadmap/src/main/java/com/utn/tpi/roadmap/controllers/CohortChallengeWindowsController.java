package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.CohortChallengeWindowsDtos.CohortChallengeWindowItem;
import com.utn.tpi.roadmap.security.CohortOwnershipGuard;
import com.utn.tpi.roadmap.services.CohortChallengeWindowsService;
import com.utn.tpi.roadmap.services.CohortChallengeWindowsService.WindowRange;
import com.utn.tpi.roadmap.services.CourseOrganizationGuard;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Ventanas de todos los desafíos de una cohorte de una vez (#452). Lo usa el
 * calendario del inicio docente, que antes necesitaba una llamada a
 * {@code /challenges/{challengeId}/window} por desafío y por curso.
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Restrictions", description = "Ventana de fechas y restricciones de desafíos")
@SuppressWarnings("PMD.CommentSize")
public class CohortChallengeWindowsController {

    /** Ventanas de la cohorte. */
    private final CohortChallengeWindowsService windows;

    /** Courses: la cohorte debe ser visible en la organización de la solicitud. */
    private final CohortOwnershipClient courses;

    /** Ownership compartido de personas sobre la cohorte. */
    private final CohortOwnershipGuard cohortOwnership;

    /**
     * Ventanas de los desafíos de la cohorte que se solapan con {@code [from, to)}.
     *
     * @param courseCohortId cohorte de la URL
     * @param from inicio del rango, inclusivo; opcional
     * @param to fin del rango, exclusivo; opcional
     * @param authentication identidad que dejó el filtro del Gateway
     * @return un item por nodo, ordenados por cierre
     */
    @GetMapping("/courses/{courseCohortId}/challenges/windows")
    @RequirePermission(value = "roadmap.challenge-window.read",
            legacyRoles = {Roles.ADMIN, Roles.COURSE_PROFESSOR})
    @Operation(summary = "Ventanas de fechas de todos los desafíos de una cohorte",
            description = "Para el calendario docente. Cada ventana es la misma que devuelve "
                    + "/challenges/{challengeId}/window?node_id=… (unidad ∩ nodo ∩ condiciones DATE de Courses "
                    + "para toda la cohorte; from inclusivo, until exclusivo, UTC). Un desafío en varios nodos "
                    + "sale una vez por nodo. Con from/to devuelve las ventanas que se solapan con [from, to). "
                    + "Excluye los desafíos sin fechas, las ventanas vacías, los nodos no disponibles, los "
                    + "desafíos dados de baja o no publicados y los roadmaps archivados. Si el Motor no responde "
                    + "las ventanas salen con title null. Ordenados por cierre; sin cierre, al final.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Ventanas de la cohorte"),
        @ApiResponse(responseCode = "400", description = "from no es anterior a to",
                content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                        schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "401", description = "Falta identidad autenticada", content = @Content),
        @ApiResponse(responseCode = "403", description = "Rol insuficiente o profesor que no es dueño",
                content = @Content),
        @ApiResponse(responseCode = "404", description = "La cohorte no pertenece a la organización de la solicitud",
                content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                        schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "503", description = "Courses no responde (cohorte o condiciones de las unidades)",
                content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                        schema = @Schema(implementation = ProblemDetail.class)))
    })
    public List<CohortChallengeWindowItem> list(
            @PathVariable("courseCohortId") UUID courseCohortId,
            @RequestParam(name = "from", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(name = "to", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            Authentication authentication) {
        WindowRange range = new WindowRange(from, to);
        if (range.invalid()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "calendar.range-invalid", from, to);
        }
        CourseOrganizationGuard.requireVisible(courses, courseCohortId);
        cohortOwnership.requireProfessorOwner(courseCohortId, authentication);
        return windows.list(courseCohortId, range);
    }
}
