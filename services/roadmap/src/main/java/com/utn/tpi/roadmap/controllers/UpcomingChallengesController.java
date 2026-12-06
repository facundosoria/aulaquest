package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.UpcomingChallengeDtos.UpcomingChallengeItem;
import com.utn.tpi.roadmap.services.CourseOrganizationGuard;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import com.utn.tpi.roadmap.services.UpcomingChallengesService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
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

import java.util.List;
import java.util.UUID;

/**
 * Próximos desafíos del alumno autenticado, para el widget del Home: los que
 * abren pronto y los abiertos con fecha de cierre, con la ventana ya resuelta.
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Upcoming challenges")
@SuppressWarnings("PMD.CommentSize")
public class UpcomingChallengesController {

    /** Próximos desafíos del roadmap del alumno. */
    private final UpcomingChallengesService upcoming;

    /** Roadmap que ve el alumno en el curso. */
    private final RoadmapResolver roadmaps;

    /** Matrícula del alumno. */
    private final EnrollmentResolver enrollments;

    /** Courses: la cohorte debe ser visible en la organización de la solicitud. */
    private final CohortOwnershipClient courses;

    /**
     * Próximos desafíos del alumno autenticado en el curso.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId alumno autenticado
     * @param groupId comisión elegida; opcional si el alumno tiene una sola
     * @param limit cantidad máxima, de 1 a 50
     * @param withinDays horizonte en días para los que todavía no abrieron, de 1 a 180
     * @return los desafíos, abiertos primero
     */
    @GetMapping("/courses/{courseId}/students/me/upcoming-challenges")
    @RequirePermission(value = "roadmap.student-progress.read", legacyRoles = {"STUDENT"})
    @PreAuthorize(Roles.PERSONS_ONLY)
    @Operation(summary = "Próximos desafíos del alumno autenticado",
            description = "Desafíos del roadmap que ve el alumno (unidades visibles de su comisión) que abren "
                    + "dentro de within_days o que ya están abiertos y tienen fecha de cierre. La ventana es la "
                    + "de la unidad intersecada con la del nodo y con las condiciones DATE de Courses de la "
                    + "unidad para la comisión del alumno, igual que el gate (from inclusivo, until exclusivo, "
                    + "UTC). Excluye las ventanas vacías, los nodos no disponibles, los desafíos dados de baja, "
                    + "las unidades que Courses no reconoce y los que el alumno ya completó. Primero los "
                    + "abiertos por cierre, después los próximos por apertura. No evalúa vidas ni "
                    + "prerrequisitos: el gate sigue decidiendo si se puede iniciar. En nodos RECOVERY el "
                    + "challenge_id es el vinculado al nodo; el gate puede abrir otro del mismo pool.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Próximos desafíos"),
        @ApiResponse(responseCode = "400", description = "limit o within_days fuera de rango, o falta "
                + "group_id con varias comisiones",
                content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                        schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "401", description = "Falta identidad autenticada", content = @Content),
        @ApiResponse(responseCode = "403", description = "Alumno no matriculado o sin roadmap visible",
                content = @Content),
        @ApiResponse(responseCode = "503", description = "Courses no responde (comisiones o condiciones de la unidad)",
                content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                        schema = @Schema(implementation = ProblemDetail.class)))
    })
    public List<UpcomingChallengeItem> myUpcoming(
            @PathVariable("courseId") UUID courseCohortId,
            @AuthenticationPrincipal UUID studentId,
            @RequestParam(name = "group_id", required = false) UUID groupId,
            @RequestParam(name = "limit", defaultValue = "" + UpcomingChallengesService.DEFAULT_LIMIT) int limit,
            @RequestParam(name = "within_days", defaultValue = "" + UpcomingChallengesService.DEFAULT_DAYS)
            int withinDays) {
        requireInRange("limit", limit, UpcomingChallengesService.MAX_LIMIT);
        requireInRange("within_days", withinDays, UpcomingChallengesService.MAX_DAYS);
        CourseOrganizationGuard.requireVisible(courses, courseCohortId);
        enrollments.requireEnrolled(courseCohortId, studentId);
        return upcoming.list(roadmaps.ofCourse(courseCohortId), studentId, groupId, limit, withinDays);
    }

    private static void requireInRange(String parameter, int value, int max) {
        if (value < 1 || value > max) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "upcoming.param-invalid", parameter, value);
        }
    }
}
