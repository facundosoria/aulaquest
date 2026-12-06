package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.ChallengeCalendarDtos.ChallengeWindowItem;
import com.utn.tpi.roadmap.services.ChallengeCalendarService;
import com.utn.tpi.roadmap.services.ChallengeCalendarService.CalendarFilter;
import com.utn.tpi.roadmap.services.CourseOrganizationGuard;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import com.utn.tpi.roadmap.services.RoadmapResolver;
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
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Calendario de desafíos del alumno autenticado (#447): las ventanas de fechas
 * de todos sus desafíos, filtrables por desafío y por rango.
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Challenge calendar")
@SuppressWarnings("PMD.CommentSize")
public class ChallengeCalendarController {

    /** Calendario del roadmap del alumno. */
    private final ChallengeCalendarService calendar;

    /** Roadmap que ve el alumno en el curso. */
    private final RoadmapResolver roadmaps;

    /** Matrícula del alumno. */
    private final EnrollmentResolver enrollments;

    /** Courses: la cohorte debe ser visible en la organización de la solicitud. */
    private final CohortOwnershipClient courses;

    /**
     * Ventanas de fechas de los desafíos del alumno autenticado en el curso.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId alumno autenticado
     * @param groupId comisión elegida; opcional si el alumno tiene una sola
     * @param challengeIds desafíos a incluir; sin valor = todos
     * @param from inicio del rango del calendario, inclusivo
     * @param to fin del rango del calendario, exclusivo
     * @param includeClosed si se incluyen las ventanas ya cerradas
     * @return los desafíos por apertura
     */
    @GetMapping("/courses/{courseId}/students/me/challenge-windows")
    @RequirePermission(value = "roadmap.student-progress.read", legacyRoles = {"STUDENT"})
    @PreAuthorize(Roles.PERSONS_ONLY)
    @Operation(summary = "Calendario de desafíos del alumno autenticado",
            description = "Desafíos con fecha del roadmap que ve el alumno (unidades visibles de su comisión), con "
                    + "la misma ventana efectiva que el gate y que upcoming-challenges: unidad ∩ nodo ∩ "
                    + "condiciones DATE de Courses para la comisión del alumno (from inclusivo, until exclusivo, "
                    + "UTC). Un desafío en varios nodos sale una vez por nodo. challenge_id (repetible) filtra "
                    + "por desafío; from/to devuelven las ventanas que se solapan con [from, to). window_status "
                    + "es upcoming, open, closed o completed; los cerrados solo salen con include_closed=true. "
                    + "Excluye los desafíos sin fechas, las ventanas vacías, los nodos no disponibles, los "
                    + "desafíos dados de baja y las unidades que Courses no reconoce. No evalúa vidas ni "
                    + "prerrequisitos. En nodos RECOVERY el challenge_id es el vinculado al nodo.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Desafíos con su ventana"),
        @ApiResponse(responseCode = "400", description = "from no es anterior a to, o falta group_id con "
                + "varias comisiones",
                content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                        schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "401", description = "Falta identidad autenticada", content = @Content),
        @ApiResponse(responseCode = "403", description = "Alumno no matriculado o sin roadmap visible",
                content = @Content),
        @ApiResponse(responseCode = "503", description = "Courses no responde (comisiones o condiciones de la unidad)",
                content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                        schema = @Schema(implementation = ProblemDetail.class)))
    })
    public List<ChallengeWindowItem> myChallengeWindows(
            @PathVariable("courseId") UUID courseCohortId,
            @AuthenticationPrincipal UUID studentId,
            @RequestParam(name = "group_id", required = false) UUID groupId,
            @RequestParam(name = "challenge_id", required = false) List<UUID> challengeIds,
            @RequestParam(name = "from", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(name = "to", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(name = "include_closed", defaultValue = "false") boolean includeClosed) {
        CalendarFilter filter = new CalendarFilter(challengeIds == null ? Set.of() : Set.copyOf(challengeIds),
                from, to, includeClosed);
        if (filter.invalidRange()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "calendar.range-invalid", from, to);
        }
        CourseOrganizationGuard.requireVisible(courses, courseCohortId);
        enrollments.requireEnrolled(courseCohortId, studentId);
        return calendar.list(roadmaps.ofCourse(courseCohortId), courseCohortId, studentId, groupId, filter);
    }
}
