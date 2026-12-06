package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.anonymization.AnonymizationRequest;
import ar.edu.utn.frc.tup.p4.dtos.anonymization.AnonymizationRunPageResponse;
import ar.edu.utn.frc.tup.p4.dtos.anonymization.AnonymizationRunResponse;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.services.AcademicRecordAnonymizer;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * HU19 - Operacion administrativa de anonimizacion del registro academico.
 *
 * <p>Es la "operacion administrativa disponible solo para el rol ADMIN" del prototipo de la HU. El
 * path sale de {@code app.paths.anonymizations}, como el resto de los controllers (Sprint 0), y no
 * tiene pantalla propia: la HU no pide front.</p>
 *
 * <p>Solo una persona con rol {@code ADMIN} puede llamarla, y ese rol tiene que venir del gateway en
 * {@code X-User-Roles} (sesion de integracion, S02b). Un microservicio no puede, aunque traiga el
 * rol: el proceso es irreversible y tiene que quedar registrado quien lo ejecuto, y eso solo tiene
 * sentido para una persona. Quien ejecuta sale del principal, nunca del pedido (AGENTS.md §6.3).</p>
 */
@RestController
@RequiredArgsConstructor
@RequestMapping(value = "${app.paths.anonymizations}", produces = "application/json")
public class AnonymizationController {

    /** El tamano de pagina por defecto del historial, igual que el listado de contenidos. */
    private static final String DEFAULT_PAGE_SIZE = "20";

    /** Descripcion comun de la respuesta 401. */
    private static final String UNAUTHORIZED = "Falta la identidad de quien llama";

    /** Descripcion comun de la respuesta 403. */
    private static final String FORBIDDEN = "Quien llama no es una persona con rol ADMIN";

    /** La anonimizacion y su historial. */
    private final AcademicRecordAnonymizer anonymizer;

    /**
     * Anonimiza un lote de alumnos (HU19-CA1).
     *
     * @param admin   quien llama, armado por el filtro de identidad
     * @param request los alumnos a anonimizar
     * @return 200 con el resumen de la ejecucion
     */
    @Operation(
            summary = "Anonimizar un lote de alumnos",
            description = "HU19: reemplaza el identificador de cada alumno en todos sus intentos por un codigo "
                    + "aleatorio nuevo, uno por alumno (D11), que no se calcula a partir del original. La nota, "
                    + "el estado y el contenido de las respuestas no cambian (CA2). No queda ninguna tabla que "
                    + "relacione el id original con el nuevo (CA3). Es todo o nada: si un alumno todavia no "
                    + "cumplio el plazo de retencion desde su ultima actividad o tiene un intento en curso, no se "
                    + "anonimiza ninguno (D13). La ejecucion queda registrada con quien la hizo, cuando y "
                    + "cuantos alumnos e intentos cambiaron, sin ids (D12). Repetir el mismo lote da 0 cambios.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Lote ejecutado; el resumen dice cuanto cambio",
                    content = @Content(schema = @Schema(implementation = AnonymizationRunResponse.class))),
            @ApiResponse(responseCode = "400", description = "El lote esta vacio, tiene un id vacio o demasiado largo, "
                    + "o supera el tamano maximo ('student_ids: anonymization.batch_too_large; max: 500')",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "401", description = UNAUTHORIZED,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "403", description = FORBIDDEN,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "409", description = "Algun alumno todavia no cumplio el plazo de retencion o "
                    + "tiene un intento en curso; no se anonimiza ninguno ('student_ids: "
                    + "anonymization.retention_not_met; blocked: 2; open_attempts: 1; recent_activity: 1'). Tambien "
                    + "si el motor le abrio un intento a un alumno mientras corria el lote ('student_ids: "
                    + "anonymization.activity_during_run; blocked: 1'): se revierte todo y se puede reintentar. Solo "
                    + "conteos: el mensaje no nombra a ningun alumno (D12)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PostMapping(consumes = "application/json")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ANONYMIZATION_WRITE, legacyRoles = Permissions.ADMIN, sensitive = true)
    public ResponseEntity<AnonymizationRunResponse> anonymize(
            @AuthenticationPrincipal final GatewayPrincipal admin,
            @Valid @RequestBody final AnonymizationRequest request) {
        return ResponseEntity.ok(anonymizer.anonymize(admin.organizationId(), admin.id(), request.studentIds()));
    }

    /**
     * El historial de ejecuciones (HU19, extra): quien, cuando y cuanto, sin ids de alumnos.
     *
     * @param admin quien llama; HU112: its organization scopes the history
     * @param page la pagina pedida, desde 0
     * @param size el tamano de pagina
     * @return 200 con una pagina del historial
     */
    @Operation(
            summary = "Historial de anonimizaciones",
            description = "HU19 (extra): las ejecuciones de la anonimizacion, de la mas nueva a la mas vieja, con "
                    + "quien la ejecuto, cuando, el plazo de retencion y los conteos. No incluye identificadores "
                    + "de alumnos, ni los originales ni los nuevos (D12).")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Pagina del historial",
                    content = @Content(schema = @Schema(implementation = AnonymizationRunPageResponse.class))),
            @ApiResponse(responseCode = "400", description = "Pagina o tamano de pagina invalidos",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "401", description = UNAUTHORIZED,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "403", description = FORBIDDEN,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ANONYMIZATION_READ, legacyRoles = Permissions.ADMIN)
    public ResponseEntity<AnonymizationRunPageResponse> history(
            @AuthenticationPrincipal final GatewayPrincipal admin,
            @Parameter(description = "Pagina pedida, desde 0") @RequestParam(defaultValue = "0") final int page,
            @Parameter(description = "Tamano de pagina pedido")
            @RequestParam(defaultValue = DEFAULT_PAGE_SIZE) final int size) {
        return ResponseEntity.ok(anonymizer.history(admin.organizationId(), page, size));
    }
}
