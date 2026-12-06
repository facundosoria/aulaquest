package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.library.SavedCriterionRequest;
import ar.edu.utn.frc.tup.p4.dtos.library.SavedCriterionResponse;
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
 * D24 T-R4 - La biblioteca de criterios sueltos de un curso.
 *
 * <p>Cualquier docente del curso la ve y la usa (HU111); escribir pide la escritura que da Cursos. Quien no es
 * docente del curso recibe 404, igual que un criterio inexistente, de otro curso o dado de baja (HU11, D8).</p>
 */
@CoursesUnavailableResponse
@RestController
@RequestMapping("${app.endpoints.saved-criteria}")
@RequiredArgsConstructor
@Validated
public class SavedCriterionController {

    /** Codigos que repiten las anotaciones de la documentacion. */
    private static final String OK = "200";
    /** Pedido invalido. */
    private static final String BAD_REQUEST = "400";
    /** No es docente del curso, o el criterio no esta en su biblioteca. */
    private static final String NOT_FOUND = "404";
    /** Docente de solo lectura. */
    private static final String FORBIDDEN = "403";
    /** La version esperada ya no es la vigente. */
    private static final String CONFLICT = "409";
    /** Lo que dice cada 404. */
    private static final String NOT_FOUND_TEXT = "No es docente del curso, o el criterio no esta en su biblioteca";
    /** Las reglas del criterio, que se repiten en el alta y la edicion, con los codigos que muestra el front. */
    private static final String CRITERION_RULES = "Clave, nombre o descripcion invalidos, con las mismas reglas y "
            + "codigos que la pregunta en errors[].params.rule: item.criterion.open_answer.criteria_key_invalid, "
            + "criteria_name_required, criteria_name_too_long, criteria_description_required o "
            + "criteria_description_too_long";

    /** La biblioteca de criterios. */
    private final SavedCriterionService service;

    /**
     * El buscador de criterios.
     *
     * @param cohortId  el curso
     * @param q         el texto a buscar
     * @param page      la pagina, base 0
     * @param size      el tamano de pagina
     * @param principal identidad inyectada por el filtro del gateway
     * @return 200 con la pagina
     */
    @Operation(summary = "Buscar criterios guardados del curso",
            description = "D24 T-R4: los criterios sueltos del curso en su version vigente, por nombre. ?q= busca en "
                    + "el nombre y la descripcion sin distinguir mayusculas ni acentos.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "Pagina de criterios"),
            @ApiResponse(responseCode = BAD_REQUEST, description = "q de mas de 100 caracteres o paginacion fuera de "
                    + "rango", content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = NOT_FOUND_TEXT,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_READ, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<PageResponseDto<SavedCriterionResponse>> searchSavedCriteria(
            @PathVariable final UUID cohortId,
            @RequestParam(required = false) final String q,
            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "debe ser mayor o igual a 0") final int page,
            @RequestParam(defaultValue = "10")
            @Min(value = 1, message = "debe ser mayor o igual a 1")
            @Max(value = SavedLibraryPaging.MAX_PAGE_SIZE,
                    message = "no puede superar " + SavedLibraryPaging.MAX_PAGE_SIZE) final int size,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(service.search(LibraryKind.CRITERION, principal.organizationId(), cohortId,
                principal.id(), q, page, size));
    }

    /**
     * Un criterio en su version vigente.
     *
     * @param cohortId    el curso
     * @param criterionId el criterio
     * @param principal   identidad inyectada por el filtro del gateway
     * @return 200 con el criterio
     */
    @Operation(summary = "Ver un criterio guardado", description = "D24 T-R4: el criterio en su version vigente.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "El criterio"),
            @ApiResponse(responseCode = NOT_FOUND, description = NOT_FOUND_TEXT,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping("/{criterionId}")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_READ, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<SavedCriterionResponse> getSavedCriterion(
            @PathVariable final UUID cohortId,
            @PathVariable final UUID criterionId,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(service.get(LibraryKind.CRITERION, principal.organizationId(), cohortId, principal.id(), criterionId));
    }

    /**
     * Guarda un criterio nuevo.
     *
     * @param cohortId  el curso
     * @param request   el criterio
     * @param principal identidad inyectada por el filtro del gateway
     * @return 201 con el criterio en su version 1
     */
    @Operation(summary = "Guardar un criterio en la biblioteca del curso",
            description = "D24 T-R4: sin peso, que es de la rubrica o la pregunta que lo use. Mismas reglas y codigos "
                    + "de error que un criterio de la pregunta (item.criterion.open_answer.criteria_*).")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Criterio guardado, version 1"),
            @ApiResponse(responseCode = BAD_REQUEST, description = CRITERION_RULES,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = "Docente del curso sin escritura",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CONFLICT, description = "Ya hay un criterio vivo del curso con esa clave "
                    + "(library.criterion.key_taken, en errors[].params.rule)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = "No es docente del curso",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PostMapping
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<SavedCriterionResponse> createSavedCriterion(
            @PathVariable final UUID cohortId,
            @Valid @RequestBody final SavedCriterionRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.create(LibraryKind.CRITERION, principal.organizationId(), cohortId, principal.id(), request));
    }

    /**
     * Edita un criterio.
     *
     * @param cohortId    el curso
     * @param criterionId el criterio
     * @param request     el texto nuevo
     * @param principal   identidad inyectada por el filtro del gateway
     * @return 200 con el criterio en su version vigente
     */
    @Operation(summary = "Editar un criterio guardado",
            description = "D24 T-R4: crea la version siguiente; si el texto es el mismo, no crea nada. Las preguntas "
                    + "y rubricas que copiaron una version anterior no cambian. DOC-02: expected_version es opcional; "
                    + "si viene y difiere de la version vigente bajo bloqueo, responde 409 library.version_stale.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "El criterio en su version vigente"),
            @ApiResponse(responseCode = BAD_REQUEST, description = CRITERION_RULES,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = "Docente del curso sin escritura",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CONFLICT, description = "expected_version no coincide con la version vigente",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = NOT_FOUND_TEXT,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PutMapping("/{criterionId}")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<SavedCriterionResponse> updateSavedCriterion(
            @PathVariable final UUID cohortId,
            @PathVariable final UUID criterionId,
            @Valid @RequestBody final SavedCriterionRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(service.update(LibraryKind.CRITERION, principal.organizationId(), cohortId, principal.id(), criterionId,
                request));
    }

    /**
     * Da de baja un criterio.
     *
     * @param cohortId    el curso
     * @param criterionId el criterio
     * @param principal   identidad inyectada por el filtro del gateway
     * @return 204
     */
    @Operation(summary = "Borrar un criterio guardado",
            description = "D24 T-R4: baja logica. Las preguntas y rubricas que lo usan no cambian.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Criterio borrado"),
            @ApiResponse(responseCode = FORBIDDEN, description = "Docente del curso sin escritura",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = NOT_FOUND_TEXT,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @DeleteMapping("/{criterionId}")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<Void> deleteSavedCriterion(
            @PathVariable final UUID cohortId,
            @PathVariable final UUID criterionId,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        service.delete(LibraryKind.CRITERION, principal.organizationId(), cohortId, principal.id(), criterionId);
        return ResponseEntity.noContent().build();
    }
}
