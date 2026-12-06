package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.appeals.AppealRequest;
import ar.edu.utn.frc.tup.p4.dtos.appeals.AppealResponse;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.services.GradeAppealService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * HU122 - El alumno apela la nota de una pregunta abierta de un intento propio y consulta sus apelaciones.
 *
 * <p>El alumno es el que trae el gateway, nunca uno que venga en el pedido (CI-75).</p>
 */
@RestController
@RequiredArgsConstructor
@RequestMapping(value = "${app.paths.attempts}", produces = "application/json")
public class StudentAppealController {

    /** Las lecturas del alumno no se cachean: cambian cuando el docente resuelve. */
    private static final String NO_STORE = "no-store";

    /** Codigo 400 para OpenAPI. */
    private static final String BAD_REQUEST = "400";

    /** Codigo 403 para OpenAPI. */
    private static final String FORBIDDEN = "403";

    /** Codigo 404 para OpenAPI. */
    private static final String NOT_FOUND = "404";

    /** Codigo 409 para OpenAPI. */
    private static final String CONFLICT = "409";

    /** Las apelaciones. */
    private final GradeAppealService appeals;

    /** HU112: the caller's organization. */
    private final OrganizationGuard organizations;

    /**
     * Apela la nota de una pregunta abierta.
     *
     * @param student       el alumno del gateway
     * @param attemptId     el intento
     * @param itemVersionId la pregunta, como la trae la revision del intento
     * @param request       el motivo
     * @return 201 con la apelacion pendiente
     */
    @PostMapping(value = "/{attemptId}/questions/{itemVersionId}/appeal", consumes = "application/json")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ATTEMPT_WRITE, legacyRoles = Permissions.STUDENT)
    @Operation(summary = "Apelar la nota de una pregunta abierta",
            description = "HU122. Solo una pregunta abierta con nota, de una entrega calificada, dentro de los 7 dias "
                    + "desde que se completo la nota. Una apelacion por pregunta. El motivo es obligatorio, hasta 1000 "
                    + "caracteres. itemVersionId es el item_version_id de la revision del intento.")
    @ApiResponse(responseCode = "201", description = "Apelacion creada, pendiente del docente")
    @ApiResponse(responseCode = BAD_REQUEST, description = "Falta el motivo o supera los 1000 caracteres",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = FORBIDDEN, description = "El intento es de otro alumno, o quien llama no es alumno",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = NOT_FOUND, description = "No existe el intento o la pregunta no es una abierta suya",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = CONFLICT, description = "La pregunta todavia no tiene nota (THEORY_APPEAL_NOT_GRADED) "
            + "o ya tiene una apelacion (THEORY_APPEAL_ALREADY_EXISTS)",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = "422", description = "Vencio el plazo para apelar (THEORY_APPEAL_DEADLINE_PASSED, "
            + "con params.deadline cuando se conoce la fecha)",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<AppealResponse> appeal(@AuthenticationPrincipal final GatewayPrincipal student,
                                                 @PathVariable final UUID attemptId,
                                                 @PathVariable final Long itemVersionId,
                                                 @Valid @RequestBody final AppealRequest request) {
        // HU112: an attempt of another organization answers the 404 of a missing one, not an ownership 403.
        organizations.requireAttempt(student, attemptId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(appeals.appeal(organizations.callerOrganization(student), student.id(), attemptId, itemVersionId,
                        request.reason()));
    }

    /**
     * Las apelaciones del alumno en un intento propio.
     *
     * @param student   el alumno del gateway
     * @param attemptId el intento
     * @return 200 con las apelaciones, posiblemente vacias
     */
    @GetMapping("/{attemptId}/appeals")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ATTEMPT_READ, legacyRoles = Permissions.STUDENT)
    @Operation(summary = "Apelaciones del intento propio",
            description = "HU122. El estado de cada apelacion: PENDING, UPHELD (se mantuvo) o MODIFIED (se modifico, "
                    + "con el puntaje anterior y el nuevo), y la respuesta del docente cuando esta resuelta.")
    @ApiResponse(responseCode = "200", description = "Las apelaciones, la mas vieja primero",
            content = @Content(array = @ArraySchema(schema = @Schema(implementation = AppealResponse.class))))
    @ApiResponse(responseCode = FORBIDDEN, description = "El intento es de otro alumno, o quien llama no es alumno",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = NOT_FOUND, description = "No existe el intento",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<List<AppealResponse>> mine(@AuthenticationPrincipal final GatewayPrincipal student,
                                                     @PathVariable final UUID attemptId) {
        organizations.requireAttempt(student, attemptId);
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, NO_STORE)
                .body(appeals.mine(organizations.callerOrganization(student), student.id(), attemptId));
    }
}
