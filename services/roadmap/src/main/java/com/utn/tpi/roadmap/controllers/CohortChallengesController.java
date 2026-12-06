package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.dtos.CohortChallengesDtos.CohortChallengeItem;
import com.utn.tpi.roadmap.security.CohortOwnershipGuard;
import com.utn.tpi.roadmap.security.PlatformAccess;
import com.utn.tpi.roadmap.security.StudentViewer;
import com.utn.tpi.roadmap.services.CohortChallengesService;
import com.utn.tpi.roadmap.services.CourseOrganizationGuard;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Desafíos publicados asignados en una cohorte, con su título (tpi-roadmap#362).
 * Lo consume Community para nombrar los desafíos de la cohorte. Alumno
 * matriculado, profesor dueño, ADMIN o GESTOR; sin filtro por alumno.
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Cohort challenges")
@SuppressWarnings("PMD.CommentSize")
public class CohortChallengesController {

    /** Desafíos de la cohorte con su título. */
    private final CohortChallengesService challenges;

    /** Matrícula del alumno. */
    private final EnrollmentResolver enrollments;

    /** Courses: la cohorte debe ser visible en la organización de la solicitud. */
    private final CohortOwnershipClient courses;

    /** Permisos de la solicitud para distinguir al alumno del staff. */
    private final PlatformAccess access;

    /** Ownership compartido de personas sobre la cohorte. */
    private final CohortOwnershipGuard cohortOwnership;

    /**
     * Desafíos publicados de la cohorte, sin repetidos. Si el Motor no responde,
     * el staff recibe igual los ids con {@code title: null} y el alumno un 503. Cubre hasta 300
     * desafíos publicados del Motor (3 páginas de 100).
     * @param courseId cohorte de la URL (courseCohortId)
     * @param authentication identidad que dejó el filtro del Gateway
     * @return los desafíos con su título
     */
    @GetMapping("/courses/{courseId}/challenges")
    @RequirePermission(value = "roadmap.graph.read", legacyRoles = {"STUDENT", "ADMIN", "PROFESSOR", "GESTOR"})
    @Operation(summary = "Listar los desafíos publicados de la cohorte con su título",
            description = "Desafíos PUBLISHED asignados en algún nodo de la cohorte, sin repetidos. "
                    + "Si el Motor no responde, el staff recibe los ids con title null y el alumno un 503. "
                    + "Ordenados por título (nulos al final) y challenge_id. Tope: 300 desafíos publicados.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Desafíos de la cohorte"),
        @ApiResponse(responseCode = "401", description = "Falta identidad autenticada", content = @Content),
        @ApiResponse(responseCode = "403", description = "Alumno no matriculado o profesor que no es dueño",
                content = @Content),
        @ApiResponse(responseCode = "503", description = "Courses no responde, o el Motor no responde y quien consulta es un alumno",
                content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                        schema = @Schema(implementation = ProblemDetail.class)))
    })
    public List<CohortChallengeItem> list(@PathVariable UUID courseId, Authentication authentication) {
        CourseOrganizationGuard.requireVisible(courses, courseId);
        Optional<UUID> student = StudentViewer.idOf(authentication, access);
        student.ifPresentOrElse(
                studentId -> enrollments.requireEnrolled(courseId, studentId),
                () -> cohortOwnership.requireProfessorOwner(courseId, authentication));
        return challenges.list(courseId, student.isEmpty());
    }
}
