package ar.edu.utn.frc.tup.p4.progress.controller;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.progress.service.StreakProgressQueries;
import ar.edu.utn.frc.tup.p4.shared.api.progress.StreakProgressResponse;
import ar.edu.utn.frc.tup.p4.shared.error.InvalidIdentityException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** HTTP adapter for the current daily goal and streak progress of a student. */
@RestController
@RequiredArgsConstructor
@Tag(name = "Progreso e Historial",
        description = "Endpoints para consulta de progreso en cursos e historial de intentos")
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class StreakProgressController {

    /** Current streak progress queries. */
    private final StreakProgressQueries streakProgressQueries;

    /**
     * Reads the authenticated student's daily goal and streak progress in a course cohort.
     *
     * @param courseId course identifier
     * @param authentication identity propagated by the Gateway
     * @return the current streak progress
     */
    @GetMapping("${app.api.private-path}/courses/{courseId}/streaks/me")
    @RequirePermission(value = "engine-challenge.my-attempt.read", legacyRoles = {"STUDENT"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(
            operationId = "getMyStreakProgress",
            summary = "Consultar el progreso de rachas del alumno en el curso",
            description = "Devuelve el progreso del alumno hacia la meta diaria y las rachas de dias y de "
                    + "desafios del curso. La identidad del alumno se toma exclusivamente de la sesion.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Progreso de rachas obtenido exitosamente",
                    content = @Content(schema = @Schema(implementation = StreakProgressResponse.class))),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403", description = "Acceso denegado o alumno no inscripto", content = @Content),
            @ApiResponse(responseCode = "404", description = "Curso no encontrado", content = @Content)
    })
    public ResponseEntity<StreakProgressResponse> getMyStreakProgress(
            @Parameter(description = "Identificador unico del curso")
            @PathVariable("courseId") UUID courseId,
            Authentication authentication) {
        UUID studentId = extractUserId(authentication);
        return ResponseEntity.ok(streakProgressQueries.getStreakProgress(
                CurrentUser.organizationOf(authentication), courseId, studentId));
    }

    private static UUID extractUserId(Authentication authentication) {
        try {
            return UUID.fromString(authentication.getName());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new InvalidIdentityException(exception);
        }
    }
}
