package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.contents.DraftSavedResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.SaveDraftRequest;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.services.impl.DraftService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.UUID;

/** HU47: autoguardado propio autorizado mediante el vale firmado. */
@RestController
@RequiredArgsConstructor
@RequestMapping(value = "${app.paths.attempts}", produces = "application/json")
public class DraftController {
    /** Transaccion de reemplazo y validacion. */
    private final DraftService drafts;

    /** HU112: the organization of every resource named by id. */
    private final OrganizationGuard organizations;

    /**
     * HU65: guarda el borrador del intento propio que abrio el motor.
     * @param student identidad del gateway
     * @param attemptId el intento de la ruta
     * @param request respuestas parciales
     * @return marca temporal del guardado, sin cache
     */
    @PutMapping("/{attemptId}/draft")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ATTEMPT_WRITE, legacyRoles = Permissions.STUDENT)
    @Operation(summary = "Reemplazar el borrador propio con versiones presentadas (CI-53, H-23)")
    @ApiResponse(responseCode = "200", description = "Borrador reemplazado; saved_at es un instante UTC")
    @ApiResponse(responseCode = "400", description = "Respuestas invalidas o versiones repetidas, ajenas o no presentadas",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = "401", description = "Falta identidad del gateway",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = "403", description = "Rol, vale o propietario no autorizado",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = "404", description = "Contenido inexistente",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = "409", description = "Entrega cerrada, vencida o sin presentacion previa. HU79: el intento "
            + "es de un cuestionario del mago, donde solo la confirmacion escribe el borrador "
            + "('quiz_mode: attempt.wizard.sequential_only')",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<DraftSavedResponse> save(@AuthenticationPrincipal final GatewayPrincipal student,
            @PathVariable final UUID attemptId,
            @Valid @RequestBody final SaveDraftRequest request) {
        // HU65: el intento que abrio el motor es la autorizacion; el dueno se valida en el servicio.
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(saveOwn(student, attemptId, request));
    }

    private DraftSavedResponse saveOwn(final GatewayPrincipal student, final UUID attemptId,
                                       final SaveDraftRequest request) {
        organizations.requireAttempt(student, attemptId);
        return drafts.save(student.id(), attemptId, request);
    }
}
