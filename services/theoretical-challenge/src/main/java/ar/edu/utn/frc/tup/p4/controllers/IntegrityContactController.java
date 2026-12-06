package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.integrity.contact.IntegrityContactHistoryItem;
import ar.edu.utn.frc.tup.p4.dtos.integrity.contact.IntegrityContactRequest;
import ar.edu.utn.frc.tup.p4.dtos.integrity.contact.IntegrityContactResponse;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.security.PermissionCheck;
import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.services.IntegrityContactService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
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
 * HU117: el profesor contacta al alumno desde una alerta de integridad.
 *
 * <p>El profesor es el que trae el gateway; el alumno destino sale de la entrega, nunca del pedido. Un profesor
 * ajeno o una evaluacion inexistente dan 404 (D8); un alumno da 403.</p>
 */
@CoursesUnavailableResponse
@RestController
@RequiredArgsConstructor
@RequestMapping(value = "${app.paths.corrections}/integrity", produces = "application/json")
public class IntegrityContactController {

    /** Codigo HTTP 200 OK para OpenAPI. */
    private static final String CODE_200 = "200";

    /** Codigo HTTP 201 Created para OpenAPI. */
    private static final String CODE_201 = "201";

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


    /** El historial de una alerta tiene datos del alumno y del profesor: nunca va a una cache compartida. */
    private static final String NO_STORE = "private, no-store";

    /** Descripcion de 401: falta identidad del gateway. */
    private static final String MISSING_IDENTITY = "Falta la identidad de quien llama";

    /** El contacto con el alumno. */
    private final IntegrityContactService contacts;

    /** HU112 - Another organization's evaluation answers the same 404 as a missing one. */
    private final OrganizationGuard organizations;

    /** Checks organization-wide integrity audit access through authz-starter. */
    private final PermissionCheck permissionCheck;

    /**
     * Registra el contacto del profesor con el alumno por una alerta de integridad (HU117).
     *
     * @param teacher       quien llama, armado por el filtro de identidad
     * @param evaluationId  la evaluacion de la alerta
     * @param flagId        la alerta
     * @param request       el mensaje para el alumno
     * @return 201 con el contacto, el estado de la alerta y si la notificacion salio
     */
    @Operation(
            summary = "Contactar al alumno por una alerta de integridad",
            description = "Guarda el mensaje del profesor y pasa la alerta de OPEN a CONTACTED; una alerta ya "
                    + "CONTACTED admite otro contacto (HU117). notified indica que el aviso se escribio en outbox, "
                    + "no confirma su entrega. Las alertas descartadas o confirmadas dan "
                    + "409 THEORY_INTEGRITY_FLAG_RESOLVED.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = CODE_201, description = "Contacto registrado",
                    content = @Content(schema = @Schema(implementation = IntegrityContactResponse.class))),
            @ApiResponse(responseCode = CODE_400, description = "Falta el mensaje o supera los 500 caracteres",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_401, description = MISSING_IDENTITY,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_403, description = "Quien llama no es profesor ni administrador",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_404, description = "La evaluacion es de un contenido ajeno o no existe, "
                    + "o no existe la alerta",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_409, description = "La alerta ya fue descartada o confirmada",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PostMapping(value = "/{evaluationId}/flags/{flagId}/contact", consumes = "application/json")
    // La migracion por curso saca al ADMIN de HU117 CA4: contacta solo un profesor del curso con escritura.
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.INTEGRITY_WRITE, legacyRoles = Permissions.PROFESSOR)
    public ResponseEntity<IntegrityContactResponse> contact(
            @AuthenticationPrincipal final GatewayPrincipal teacher,
            @PathVariable final UUID evaluationId,
            @PathVariable final UUID flagId,
            @Valid @RequestBody final IntegrityContactRequest request) {
        organizations.requireEvaluation(teacher, evaluationId);
        return ResponseEntity.status(HttpStatus.CREATED).body(contacts.contact(teacher.organizationId(), teacher.id(),
                evaluationId, flagId, request.message()));
    }

    /**
     * Lee el historial de contactos de una alerta de integridad (HU117).
     *
     * @param teacher      quien llama, armado por el filtro de identidad
     * @param evaluationId la evaluacion de la alerta
     * @param flagId       la alerta
     * @return 200 con los contactos de la alerta, de lo mas viejo a lo mas nuevo
     */
    @Operation(
            summary = "Leer el historial de contactos con el alumno de una alerta de integridad",
            description = "Devuelve cada contacto guardado (quien, cuando y el mensaje), en orden cronologico. "
                    + "Solo lo lee el profesor autor de la evaluacion o un administrador (HU117).")
    @ApiResponses(value = {
            @ApiResponse(responseCode = CODE_200, description = "Historial de contactos de la alerta",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = IntegrityContactHistoryItem.class)))),
            @ApiResponse(responseCode = CODE_401, description = MISSING_IDENTITY,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_403, description = "Quien llama no es profesor ni administrador",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_404, description = "La evaluacion es de un contenido ajeno o no existe, "
                    + "o la alerta no existe en esa evaluacion",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @ApiResponse(responseCode = "404", description = "Evaluacion o alerta inexistente o ajena",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @GetMapping("/{evaluationId}/flags/{flagId}/contacts")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.INTEGRITY_READ,
            legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR, Permissions.ADMIN})
    public ResponseEntity<List<IntegrityContactHistoryItem>> history(
            @AuthenticationPrincipal final GatewayPrincipal teacher,
            @PathVariable final UUID evaluationId,
            @PathVariable final UUID flagId) {
        organizations.requireEvaluation(teacher, evaluationId);
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, NO_STORE)
                .body(contacts.history(teacher.organizationId(), teacher.id(),
                        permissionCheck.holds(Permissions.INTEGRITY_AUDIT, Permissions.ADMIN), evaluationId, flagId));
    }
}
