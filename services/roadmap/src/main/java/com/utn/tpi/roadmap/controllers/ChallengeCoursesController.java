package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.dtos.ChallengeCourseDto;
import com.utn.tpi.roadmap.dtos.ChallengeWorldDto;
import com.utn.tpi.roadmap.services.ChallengeCoursesService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Consulta de cursos que tienen asignado un desafío (#216).
 * ADMIN y GESTOR ven todos; el PROFESSOR solo los cursos de los que es dueño
 * (ownership M2M contra Courses). Falla cerrado: sin Courses, 503.
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Challenges", description = "Asignación y consulta de desafíos en roadmaps")
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class ChallengeCoursesController {

    /** Cursos y mundo de cada desafío. */
    private final ChallengeCoursesService challengeCourses;

    /**
     * Lista los cursos y nodos que tienen asignado el desafío (#216).
     * ADMIN y GESTOR ven todos; al PROFESSOR se le dejan solo los cursos de los
     * que es dueño. 503 si Courses no responde al validar el ownership.
     * @param challengeId identificador del desafío
     * @param professorId X-User-Id que puso el Gateway
     * @return pares curso-nodo asociados
     */
    @GetMapping("/challenges/{challengeId}/courses")
    @RequirePermission(value = "roadmap.challenge-pool.read", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Listar cursos con un desafío asignado",
            description = "Devuelve los pares curso y nodo donde está colocado el desafío. El PROFESSOR "
                    + "solo ve los cursos de los que es dueño; 503 si Courses no responde.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Cursos asociados al desafío"),
        @ApiResponse(responseCode = "400", description = "Identificador de desafío inválido", content = @Content),
        @ApiResponse(responseCode = "401", description = "Falta identidad autenticada", content = @Content),
        @ApiResponse(responseCode = "403", description = "Rol insuficiente", content = @Content),
        @ApiResponse(responseCode = "503", description = "Courses no responde", content = @Content)
    })
    public List<ChallengeCourseDto> findCoursesByChallengeId(
            @PathVariable("challengeId") UUID challengeId,
            @AuthenticationPrincipal UUID professorId) {
        return challengeCourses.coursesOf(challengeId, professorId);
    }

    /**
     * Consulta el mundo/bioma donde está asignado el desafío (HU-74 Modo Arcade).
     * @param challengeId identificador del desafío
     * @param courseId curso o cohorte opcional
     * @return información del mundo y sección
     */
    @GetMapping("/challenges/{challengeId}/world")
    @RequirePermission(value = "roadmap.graph.read", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"})
    @Operation(summary = "Consultar el mundo de un desafío",
            description = "Devuelve el bioma visual de la sección donde está asignado el desafío. "
                    + "Si pertenece a más de un curso y no se indica course_id, se devuelve determinísticamente "
                    + "la asignación del roadmap principal de menor cohorte y posición pedagógica. "
                    + "404 si el desafío no está en ningún nodo.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Mundo y sección del desafío"),
        @ApiResponse(responseCode = "400", description = "Identificador de desafío inválido", content = @Content),
        @ApiResponse(responseCode = "401", description = "Falta identidad autenticada", content = @Content),
        @ApiResponse(responseCode = "403", description = "Rol insuficiente", content = @Content),
        @ApiResponse(responseCode = "404", description = "El desafío no está en ningún nodo del roadmap", content = @Content)
    })
    public ChallengeWorldDto findWorldByChallengeId(
            @PathVariable("challengeId") UUID challengeId,
            @RequestParam(name = "course_id", required = false) UUID courseId) {
        return challengeCourses.worldOf(challengeId, courseId);
    }
}
