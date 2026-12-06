package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.telemetry.TelemetryAcceptedResponse;
import ar.edu.utn.frc.tup.p4.dtos.telemetry.TelemetryBatchRequest;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.services.impl.AttemptTelemetryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** HU113: recibe hechos de telemetría del alumno dueño de un intento abierto. */
@RestController
@RequiredArgsConstructor
@RequestMapping(value = "${app.paths.attempts}", produces = "application/json")
public class AttemptTelemetryController {
    /** Ingesta validada e idempotente. */
    private final AttemptTelemetryService telemetry;

    /** HU112: the attempt has to be of the caller's organization. */
    private final OrganizationGuard organizations;

    /** Guarda un lote sin exponer su contenido en respuestas de lectura.
     * @param student identidad del gateway
     * @param attemptId intento de la ruta
     * @param request hechos recibidos
     * @param servletRequest pedido HTTP para comprobar el tamaño original
     * @return acuse 202 con la cantidad aceptada
     */
    @PostMapping("/{attemptId}/telemetry")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.TELEMETRY_WRITE, legacyRoles = Permissions.STUDENT)
    @Operation(summary = "Registrar telemetría de un intento (HU113)")
    @ApiResponse(responseCode = "202", description = "Lote aceptado, incluidos reintentos idempotentes")
    @ApiResponse(responseCode = "401", description = "Falta identidad del gateway",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = "403", description = "El principal no tiene rol STUDENT",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = "400", description = "Evento inválido o pregunta ajena al contenido",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = "404", description = "Intento inexistente o ajeno",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = "409", description = "Intento cerrado o vencido",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = "413", description = "Lote o cuerpo demasiado grande",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = "429", description = "Demasiados lotes; incluye Retry-After",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<TelemetryAcceptedResponse> accept(@AuthenticationPrincipal final GatewayPrincipal student,
            @PathVariable final UUID attemptId, @Valid @RequestBody final TelemetryBatchRequest request,
            final HttpServletRequest servletRequest) {
        // HU112: an attempt of another organization answers the same 404 as a missing one, before any write.
        organizations.requireAttempt(student, attemptId);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(new TelemetryAcceptedResponse(telemetry.accept(student.id(), attemptId, request,
                        servletRequest.getContentLengthLong())));
    }
}
