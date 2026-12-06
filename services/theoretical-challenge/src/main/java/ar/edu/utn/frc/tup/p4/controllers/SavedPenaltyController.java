package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.library.SavedCriterionResponse;
import ar.edu.utn.frc.tup.p4.dtos.library.SavedPenaltyRequest;
import ar.edu.utn.frc.tup.p4.models.LibraryKind;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.services.SavedCriterionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Penalizaciones (2026-11-12) - La biblioteca de penalizaciones sueltas de un curso.
 *
 * <p>Es la biblioteca de criterios (D24 T-R4, {@link SavedCriterionController}) con otro tipo
 * ({@link LibraryKind#PENALTY}): mismo acceso, mismas versiones y mismas reglas, pero sus filas, sus claves y su
 * buscador son aparte. La respuesta tiene la forma de un criterio suelto ({@code id}, {@code version}, {@code key},
 * {@code name}, {@code description}). Un criterio pedido por esta ruta da 404, igual que uno inexistente.</p>
 */
@CoursesUnavailableResponse
@RestController
@RequestMapping("${app.endpoints.saved-penalties}")
@RequiredArgsConstructor
@Validated
public class SavedPenaltyController {

    /** Codigos que repiten las anotaciones de la documentacion. */
    private static final String OK = "200";
    /** Pedido invalido. */
    private static final String BAD_REQUEST = "400";
    /** No es docente del curso, o la penalizacion no esta en su biblioteca. */
    private static final String NOT_FOUND = "404";
    /** Docente de solo lectura. */
    private static final String FORBIDDEN = "403";
    /** Clave tomada o version esperada vieja. */
    private static final String CONFLICT = "409";
    /** Lo que dice cada 404. */
    private static final String NOT_FOUND_TEXT = "No es docente del curso, o la penalizacion no esta en su biblioteca";
    /** Las reglas de la penalizacion, que se repiten en el alta y la edicion. */
    private static final String PENALTY_RULES = "Clave, nombre o descripcion invalidos, con las mismas reglas y "
            + "codigos que la pregunta en errors[].params.rule: item.criterion.open_answer.penalties_key_invalid, "
            + "penalties_name_required, penalties_name_too_long, penalties_description_required o "
            + "penalties_description_too_long";

    /** La biblioteca, que guarda criterios y penalizaciones igual. */
    private final SavedCriterionService service;

    /**
     * El buscador de penalizaciones.
     *
     * @param cohortId  el curso
     * @param q         el texto a buscar
     * @param page      la pagina, base 0
     * @param size      el tamano de pagina
     * @param principal identidad inyectada por el filtro del gateway
     * @return 200 con la pagina
     */
    @Operation(summary = "Buscar penalizaciones guardadas del curso",
            description = "Penalizaciones: las penalizaciones sueltas del curso en su version vigente, por nombre. ?q= "
                    + "busca en el nombre y la descripcion sin distinguir mayusculas ni acentos.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "Pagina de penalizaciones"),
            @ApiResponse(responseCode = BAD_REQUEST, description = "q de mas de 100 caracteres o paginacion fuera de "
                    + "rango", content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = NOT_FOUND_TEXT,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_READ, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<PageResponseDto<SavedCriterionResponse>> searchSavedPenalties(
            @PathVariable final UUID cohortId,
            @RequestParam(required = false) final String q,
            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "debe ser mayor o igual a 0") final int page,
            @RequestParam(defaultValue = "10")
            @Min(value = 1, message = "debe ser mayor o igual a 1")
            @Max(value = SavedLibraryPaging.MAX_PAGE_SIZE,
                    message = "no puede superar " + SavedLibraryPaging.MAX_PAGE_SIZE) final int size,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(service.search(LibraryKind.PENALTY, principal.organizationId(), cohortId,
                principal.id(), q, page, size));
    }

    /**
     * Una penalizacion en su version vigente.
     *
     * @param cohortId  el curso
     * @param penaltyId la penalizacion
     * @param principal identidad inyectada por el filtro del gateway
     * @return 200 con la penalizacion
     */
    @Operation(summary = "Ver una penalizacion guardada",
            description = "Penalizaciones: la penalizacion en su version vigente.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "La penalizacion"),
            @ApiResponse(responseCode = NOT_FOUND, description = NOT_FOUND_TEXT,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping("/{penaltyId}")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_READ, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<SavedCriterionResponse> getSavedPenalty(
            @PathVariable final UUID cohortId,
            @PathVariable final UUID penaltyId,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(service.get(LibraryKind.PENALTY, principal.organizationId(), cohortId,
                principal.id(), penaltyId));
    }

    /**
     * Guarda una penalizacion nueva.
     *
     * @param cohortId  el curso
     * @param request   la penalizacion
     * @param principal identidad inyectada por el filtro del gateway
     * @return 201 con la penalizacion en su version 1
     */
    @Operation(summary = "Guardar una penalizacion en la biblioteca del curso",
            description = "Penalizaciones: sin porcentaje, que es del conjunto o la pregunta que la use. Mismas reglas "
                    + "y codigos de error que una penalizacion de la pregunta (item.criterion.open_answer.penalties_*).")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Penalizacion guardada, version 1"),
            @ApiResponse(responseCode = BAD_REQUEST, description = PENALTY_RULES,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = "Docente del curso sin escritura",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CONFLICT, description = "Ya hay una penalizacion viva del curso con esa clave "
                    + "(library.penalty.key_taken, en errors[].params.rule)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = "No es docente del curso",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PostMapping
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<SavedCriterionResponse> createSavedPenalty(
            @PathVariable final UUID cohortId,
            @Valid @RequestBody final SavedPenaltyRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(LibraryKind.PENALTY,
                principal.organizationId(), cohortId, principal.id(), request.asEntry()));
    }

    /**
     * Edita una penalizacion.
     *
     * @param cohortId  el curso
     * @param penaltyId la penalizacion
     * @param request   el texto nuevo
     * @param principal identidad inyectada por el filtro del gateway
     * @return 200 con la penalizacion en su version vigente
     */
    @Operation(summary = "Editar una penalizacion guardada",
            description = "Penalizaciones: crea la version siguiente; si el texto es el mismo, no crea nada. Las "
                    + "preguntas y conjuntos que copiaron una version anterior no cambian. expected_version es "
                    + "opcional; si viene y difiere de la version vigente bajo bloqueo, responde 409 "
                    + "library.version_stale.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "La penalizacion en su version vigente"),
            @ApiResponse(responseCode = BAD_REQUEST, description = PENALTY_RULES,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = "Docente del curso sin escritura",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CONFLICT, description = "Clave de otra penalizacion viva "
                    + "(library.penalty.key_taken) o expected_version vieja (library.version_stale)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = NOT_FOUND_TEXT,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PutMapping("/{penaltyId}")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<SavedCriterionResponse> updateSavedPenalty(
            @PathVariable final UUID cohortId,
            @PathVariable final UUID penaltyId,
            @Valid @RequestBody final SavedPenaltyRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(service.update(LibraryKind.PENALTY, principal.organizationId(), cohortId,
                principal.id(), penaltyId, request.asEntry()));
    }

    /**
     * Da de baja una penalizacion.
     *
     * @param cohortId  el curso
     * @param penaltyId la penalizacion
     * @param principal identidad inyectada por el filtro del gateway
     * @return 204
     */
    @Operation(summary = "Borrar una penalizacion guardada",
            description = "Penalizaciones: baja logica. Las preguntas y conjuntos que la usan no cambian.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Penalizacion borrada"),
            @ApiResponse(responseCode = FORBIDDEN, description = "Docente del curso sin escritura",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = NOT_FOUND_TEXT,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @DeleteMapping("/{penaltyId}")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<Void> deleteSavedPenalty(
            @PathVariable final UUID cohortId,
            @PathVariable final UUID penaltyId,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        service.delete(LibraryKind.PENALTY, principal.organizationId(), cohortId, principal.id(), penaltyId);
        return ResponseEntity.noContent().build();
    }
}
