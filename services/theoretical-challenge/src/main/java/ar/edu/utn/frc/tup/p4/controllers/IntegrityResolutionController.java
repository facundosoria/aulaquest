package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.integrity.resolution.IntegrityResolutionRequest;
import ar.edu.utn.frc.tup.p4.dtos.integrity.resolution.IntegrityResolutionResponse;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.services.IntegrityResolutionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * HU116 - El profesor resuelve una alerta de integridad: descartarla, anular la pregunta o anular el intento.
 *
 * <p>El profesor es el que trae el gateway; el request nunca dice quien resuelve. Un profesor ajeno o una
 * evaluacion inexistente dan 404 (D8); un alumno da 403.</p>
 */
@CoursesUnavailableResponse
@RestController
@RequiredArgsConstructor
@RequestMapping(value = "${app.paths.corrections}/integrity", produces = "application/json")
public class IntegrityResolutionController {

    /** Codigo HTTP 200 OK para OpenAPI. */
    private static final String CODE_200 = "200";

    /** Codigo HTTP 400 Bad Request para OpenAPI. */
    private static final String CODE_400 = "400";

    /** Codigo HTTP 401 Unauthorized para OpenAPI. */
    private static final String CODE_401 = "401";

    /** Codigo HTTP 403 Forbidden para OpenAPI. */
    private static final String CODE_403 = "403";

    /** Codigo HTTP 404 Not Found para OpenAPI. */
    private static final String CODE_404 = "404";

    /** Codigo HTTP 409 Conflict para OpenAPI. */
    private static final String CODE_409 = "409";


    /** Descripcion de 401: falta identidad del gateway. */
    private static final String MISSING_IDENTITY = "Falta la identidad de quien llama";

    /** La resolucion de alertas. */
    private final IntegrityResolutionService resolutions;

    /** HU112 - Another organization's evaluation answers the same 404 as a missing one. */
    private final OrganizationGuard organizations;

    /**
     * Resuelve una alerta de integridad de una evaluacion del profesor (HU116).
     *
     * @param teacher  quien llama, armado por el filtro de identidad
     * @param evaluationId la evaluacion revisada
     * @param flagId   la alerta a resolver
     * @param request  la decision y el motivo
     * @return 200 con la alerta resuelta y las notas antes y despues
     */
    @Operation(
            summary = "Resolver una alerta de integridad",
            description = "HU116: descarta la alerta (DISMISS), anula la pregunta alertada (ANNUL_ITEM) o anula el "
                    + "intento (ANNUL_ATTEMPT). Anular exige un motivo de 10 a 500 caracteres y rectifica la nota con "
                    + "origen INTEGRITY, con CHALLENGE_GRADE_RECTIFIED en la outbox. Todo ocurre en una sola transaccion. "
                    + "Solo el profesor del contenido o un ADMIN pueden resolver.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = CODE_200, description = "Alerta resuelta",
                    content = @Content(schema = @Schema(implementation = IntegrityResolutionResponse.class))),
            @ApiResponse(responseCode = CODE_400, description = "Falta la decision, o falta el motivo para anular "
                    + "(reason: integrity.reason.required) o supera 500 caracteres (reason: integrity.reason.too_long)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_401, description = MISSING_IDENTITY,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_403, description = "Quien llama no es profesor ni ADMIN",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_404, description = "No existe la evaluacion, la alerta, o la evaluacion es "
                    + "de un contenido ajeno (D8)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_409, description = "La alerta ya fue descartada o confirmada, la pregunta "
                    + "todavia no fue corregida, o la evaluacion ya no admite cambios de nota",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PatchMapping(value = "/{evaluationId}/flags/{flagId}", consumes = "application/json")
    // La migracion por curso saca al ADMIN de HU116 CA1: resuelve solo un profesor del curso con escritura.
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.INTEGRITY_WRITE, legacyRoles = Permissions.PROFESSOR)
    public ResponseEntity<IntegrityResolutionResponse> resolve(
            @AuthenticationPrincipal final GatewayPrincipal teacher,
            @PathVariable final UUID evaluationId,
            @PathVariable final UUID flagId,
            @Valid @RequestBody final IntegrityResolutionRequest request) {
        organizations.requireEvaluation(teacher, evaluationId);
        return ResponseEntity.ok(resolutions.resolve(teacher.organizationId(), evaluationId, flagId, teacher.id(),
                request));
    }
}
