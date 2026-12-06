package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.library.SavedPenaltySetRequest;
import ar.edu.utn.frc.tup.p4.dtos.library.SavedPenaltySetResponse;
import ar.edu.utn.frc.tup.p4.models.LibraryKind;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.services.SavedRubricService;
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
 * Penalizaciones (2026-11-12) - La biblioteca de conjuntos de penalizaciones de un curso.
 *
 * <p>Es la biblioteca de rubricas (D24 T-R4, {@link SavedRubricController}) con otro tipo
 * ({@link LibraryKind#PENALTY}): mismo acceso y mismas versiones, y cada penalizacion del conjunto se guarda o se
 * reusa suelta igual que un criterio de una rubrica. Un conjunto no tiene texto propio y sus porcentajes suman hasta
 * 100. Una rubrica pedida por esta ruta da 404, igual que una inexistente.</p>
 */
@CoursesUnavailableResponse
@RestController
@RequestMapping("${app.endpoints.saved-penalty-sets}")
@RequiredArgsConstructor
@Validated
public class SavedPenaltySetController {

    /** Codigos que repiten las anotaciones de la documentacion. */
    private static final String OK = "200";
    /** Pedido invalido. */
    private static final String BAD_REQUEST = "400";
    /** No es docente del curso, o el conjunto no esta en su biblioteca. */
    private static final String NOT_FOUND = "404";
    /** Docente de solo lectura. */
    private static final String FORBIDDEN = "403";
    /** Una penalizacion cambiada sobre una version que ya no es la vigente. */
    private static final String CONFLICT = "409";
    /** Una penalizacion del cuerpo que no esta en la biblioteca. */
    private static final String UNPROCESSABLE = "422";
    /** Lo que dice cada 404. */
    private static final String NOT_FOUND_TEXT = "No es docente del curso, o el conjunto no esta en su biblioteca";
    /** Las reglas de las penalizaciones, que se repiten en el alta y la edicion. */
    private static final String PENALTY_RULES = "Nombre, descripcion o penalizaciones invalidos: mismas reglas y "
            + "codigos que la pregunta (item.criterion.open_answer.penalties_*, incluidos los porcentajes de hasta 2 "
            + "decimales, penalties_weight_scale, y penalties_weights_sum si suman mas de 100); sin penalizaciones, "
            + "library.penalty_set.content_required en penalties; o un penalties[i].saved_penalty_id sin su "
            + "saved_penalty_version (library.penalty.version_required)";
    /** Un saved_penalty_id o su version que no estan en la biblioteca. */
    private static final String PENALTY_NOT_FOUND = "Un penalties[i].saved_penalty_id no esta en la biblioteca de "
            + "penalizaciones del curso (library.penalty.not_found), o su saved_penalty_version no existe "
            + "(library.penalty.version_not_found)";
    /** Una penalizacion que otro docente edito despues de la version de la que partio el conjunto. */
    private static final String PENALTY_STALE = "Una penalizacion cambia el texto de una saved_penalty_version que "
            + "ya no es la vigente: otro docente la edito (library.penalty.version_stale, con currentVersion)";

    /** La biblioteca, que guarda rubricas y conjuntos de penalizaciones igual. */
    private final SavedRubricService service;

    /**
     * El buscador de conjuntos.
     *
     * @param cohortId  el curso
     * @param q         el texto a buscar
     * @param page      la pagina, base 0
     * @param size      el tamano de pagina
     * @param principal identidad inyectada por el filtro del gateway
     * @return 200 con la pagina
     */
    @Operation(summary = "Buscar conjuntos de penalizaciones guardados del curso",
            description = "Penalizaciones: los conjuntos del curso en su version vigente, con sus penalizaciones, por "
                    + "nombre. ?q= busca en el nombre, la descripcion y los nombres de sus penalizaciones, sin "
                    + "distinguir mayusculas ni acentos.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "Pagina de conjuntos"),
            @ApiResponse(responseCode = BAD_REQUEST, description = "q de mas de 100 caracteres o paginacion fuera de "
                    + "rango", content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = NOT_FOUND_TEXT,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_READ, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<PageResponseDto<SavedPenaltySetResponse>> searchSavedPenaltySets(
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
                principal.id(), q, page, size).map(SavedPenaltySetResponse::of));
    }

    /**
     * Un conjunto en su version vigente.
     *
     * @param cohortId  el curso
     * @param setId     el conjunto
     * @param principal identidad inyectada por el filtro del gateway
     * @return 200 con el conjunto
     */
    @Operation(summary = "Ver un conjunto de penalizaciones guardado",
            description = "Penalizaciones: el conjunto en su version vigente, con sus penalizaciones.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "El conjunto"),
            @ApiResponse(responseCode = NOT_FOUND, description = NOT_FOUND_TEXT,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping("/{setId}")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_READ, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<SavedPenaltySetResponse> getSavedPenaltySet(
            @PathVariable final UUID cohortId,
            @PathVariable final UUID setId,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(SavedPenaltySetResponse.of(service.get(LibraryKind.PENALTY,
                principal.organizationId(), cohortId, principal.id(), setId)));
    }

    /**
     * Guarda un conjunto nuevo.
     *
     * @param cohortId  el curso
     * @param request   el conjunto
     * @param principal identidad inyectada por el filtro del gateway
     * @return 201 con el conjunto en su version 1
     */
    @Operation(summary = "Guardar un conjunto de penalizaciones en la biblioteca del curso",
            description = "Penalizaciones: cada penalizacion sin saved_penalty_id se guarda tambien suelta, en la misma "
                    + "transaccion. Una con saved_penalty_id usa esa penalizacion: su version vigente si el texto es "
                    + "el mismo, o una version nueva si cambio. Con un texto cambiado sobre una saved_penalty_version "
                    + "que ya no es la vigente, 409.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Conjunto guardado, version 1"),
            @ApiResponse(responseCode = BAD_REQUEST, description = PENALTY_RULES,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = "Docente del curso sin escritura",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = NOT_FOUND_TEXT,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CONFLICT, description = PENALTY_STALE,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = UNPROCESSABLE, description = PENALTY_NOT_FOUND,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PostMapping
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<SavedPenaltySetResponse> createSavedPenaltySet(
            @PathVariable final UUID cohortId,
            @Valid @RequestBody final SavedPenaltySetRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED).body(SavedPenaltySetResponse.of(service.create(
                LibraryKind.PENALTY, principal.organizationId(), cohortId, principal.id(), request.asEntry())));
    }

    /**
     * Edita un conjunto.
     *
     * @param cohortId  el curso
     * @param setId     el conjunto
     * @param request   el conjunto nuevo
     * @param principal identidad inyectada por el filtro del gateway
     * @return 200 con el conjunto en su version nueva
     */
    @Operation(summary = "Editar un conjunto de penalizaciones guardado",
            description = "Penalizaciones: crea la version siguiente. Las preguntas que copiaron una version anterior "
                    + "no cambian. Para no volver a guardar sueltas las penalizaciones, reenviar el saved_penalty_id y "
                    + "la saved_penalty_version que devolvio el conjunto. expected_version es opcional; si viene y "
                    + "difiere de la version vigente bajo bloqueo, responde 409 library.version_stale.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "El conjunto en su version nueva"),
            @ApiResponse(responseCode = BAD_REQUEST, description = PENALTY_RULES,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = "Docente del curso sin escritura",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = NOT_FOUND_TEXT,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CONFLICT, description = PENALTY_STALE + ", o expected_version vieja "
                    + "(library.version_stale)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = UNPROCESSABLE, description = PENALTY_NOT_FOUND,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PutMapping("/{setId}")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<SavedPenaltySetResponse> updateSavedPenaltySet(
            @PathVariable final UUID cohortId,
            @PathVariable final UUID setId,
            @Valid @RequestBody final SavedPenaltySetRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(SavedPenaltySetResponse.of(service.update(LibraryKind.PENALTY,
                principal.organizationId(), cohortId, principal.id(), setId, request.asEntry())));
    }

    /**
     * Da de baja un conjunto.
     *
     * @param cohortId  el curso
     * @param setId     el conjunto
     * @param principal identidad inyectada por el filtro del gateway
     * @return 204
     */
    @Operation(summary = "Borrar un conjunto de penalizaciones guardado",
            description = "Penalizaciones: baja logica. Sus penalizaciones sueltas y las preguntas que lo usan no "
                    + "cambian.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Conjunto borrado"),
            @ApiResponse(responseCode = FORBIDDEN, description = "Docente del curso sin escritura",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = NOT_FOUND_TEXT,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @DeleteMapping("/{setId}")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<Void> deleteSavedPenaltySet(
            @PathVariable final UUID cohortId,
            @PathVariable final UUID setId,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        service.delete(LibraryKind.PENALTY, principal.organizationId(), cohortId, principal.id(), setId);
        return ResponseEntity.noContent().build();
    }
}
