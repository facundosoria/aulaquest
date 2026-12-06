package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.library.SavedRubricRequest;
import ar.edu.utn.frc.tup.p4.dtos.library.SavedRubricResponse;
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
 * D24 T-R4 - La biblioteca de rubricas de un curso. Mismo acceso que {@link SavedCriterionController}.
 */
@CoursesUnavailableResponse
@RestController
@RequestMapping("${app.endpoints.saved-rubrics}")
@RequiredArgsConstructor
@Validated
public class SavedRubricController {

    /** Codigos que repiten las anotaciones de la documentacion. */
    private static final String OK = "200";
    /** Pedido invalido. */
    private static final String BAD_REQUEST = "400";
    /** No es docente del curso, o la rubrica no esta en su biblioteca. */
    private static final String NOT_FOUND = "404";
    /** Docente de solo lectura. */
    private static final String FORBIDDEN = "403";
    /** Un criterio cambiado sobre una version que ya no es la vigente. */
    private static final String CONFLICT = "409";
    /** Un criterio del cuerpo que no esta en la biblioteca. */
    private static final String UNPROCESSABLE = "422";
    /** Lo que dice cada 404. */
    private static final String NOT_FOUND_TEXT = "No es docente del curso, o la rubrica no esta en su biblioteca";
    /** Las reglas de los criterios, que se repiten en el alta y la edicion. */
    private static final String CRITERIA_RULES = "Nombre, descripcion, texto o criterios invalidos: mismas reglas y "
            + "codigos que la pregunta (item.criterion.open_answer.criteria_*, incluidos los pesos de hasta 2 "
            + "decimales, criteria_weight_scale, y grading_instructions_too_long para un texto de mas de 4000); sin "
            + "criterios ni texto, library.rubric.content_required en general_instructions; o un "
            + "criteria[i].saved_criterion_id sin su saved_criterion_version (library.criterion.version_required)";
    /** Un saved_criterion_id o su version que no estan en la biblioteca. */
    private static final String CRITERION_NOT_FOUND = "Un criteria[i].saved_criterion_id no esta en la biblioteca "
            + "del curso (library.criterion.not_found), o su saved_criterion_version no existe "
            + "(library.criterion.version_not_found)";
    /** Un criterio que otro docente edito despues de la version de la que partio la rubrica. */
    private static final String CRITERION_STALE = "Un criterio cambia el texto de una saved_criterion_version "
            + "que ya no es la vigente: otro docente lo edito (library.criterion.version_stale, con currentVersion)";

    /** La biblioteca de rubricas. */
    private final SavedRubricService service;

    /**
     * El buscador de rubricas.
     *
     * @param cohortId  el curso
     * @param q         el texto a buscar
     * @param page      la pagina, base 0
     * @param size      el tamano de pagina
     * @param principal identidad inyectada por el filtro del gateway
     * @return 200 con la pagina
     */
    @Operation(summary = "Buscar rubricas guardadas del curso",
            description = "D24 T-R4: las rubricas del curso en su version vigente, con sus criterios, por nombre. "
                    + "?q= busca en el nombre, la descripcion, el texto (general_instructions) y los nombres de sus "
                    + "criterios, sin distinguir mayusculas ni acentos.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "Pagina de rubricas"),
            @ApiResponse(responseCode = BAD_REQUEST, description = "q de mas de 100 caracteres o paginacion fuera de "
                    + "rango", content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = NOT_FOUND_TEXT,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_READ, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<PageResponseDto<SavedRubricResponse>> searchSavedRubrics(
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
     * Una rubrica en su version vigente.
     *
     * @param cohortId  el curso
     * @param rubricId  la rubrica
     * @param principal identidad inyectada por el filtro del gateway
     * @return 200 con la rubrica
     */
    @Operation(summary = "Ver una rubrica guardada",
            description = "D24 T-R4: la rubrica en su version vigente, con sus criterios en orden.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "La rubrica"),
            @ApiResponse(responseCode = NOT_FOUND, description = NOT_FOUND_TEXT,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping("/{rubricId}")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_READ, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<SavedRubricResponse> getSavedRubric(
            @PathVariable final UUID cohortId,
            @PathVariable final UUID rubricId,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(service.get(LibraryKind.CRITERION, principal.organizationId(), cohortId, principal.id(), rubricId));
    }

    /**
     * Guarda una rubrica nueva.
     *
     * @param cohortId  el curso
     * @param request   la rubrica
     * @param principal identidad inyectada por el filtro del gateway
     * @return 201 con la rubrica en su version 1
     */
    @Operation(summary = "Guardar una rubrica en la biblioteca del curso",
            description = "D24 T-R4: la rubrica puede ser un texto (general_instructions), criterios, o las dos "
                    + "cosas. Cada criterio sin saved_criterion_id se guarda tambien suelto, en la misma "
                    + "transaccion. Uno con saved_criterion_id usa ese criterio: su version vigente si el texto es el "
                    + "mismo, o una version nueva si cambio. Con un texto cambiado sobre una saved_criterion_version "
                    + "que ya no es la vigente, 409.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Rubrica guardada, version 1"),
            @ApiResponse(responseCode = BAD_REQUEST, description = CRITERIA_RULES,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = "Docente del curso sin escritura",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = NOT_FOUND_TEXT,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CONFLICT, description = CRITERION_STALE,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = UNPROCESSABLE, description = CRITERION_NOT_FOUND,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PostMapping
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<SavedRubricResponse> createSavedRubric(
            @PathVariable final UUID cohortId,
            @Valid @RequestBody final SavedRubricRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.create(LibraryKind.CRITERION, principal.organizationId(), cohortId, principal.id(), request));
    }

    /**
     * Edita una rubrica.
     *
     * @param cohortId  el curso
     * @param rubricId  la rubrica
     * @param request   el contenido nuevo
     * @param principal identidad inyectada por el filtro del gateway
     * @return 200 con la rubrica en su version nueva
     */
    @Operation(summary = "Editar una rubrica guardada",
            description = "D24 T-R4: crea la version siguiente, con los criterios como en el alta. Reenviar el "
                    + "saved_criterion_id y la saved_criterion_version que devolvio cada criterio: sin el id, el "
                    + "criterio se vuelve a guardar suelto. Las preguntas que copiaron una version anterior no "
                    + "cambian. DOC-02: expected_version es opcional; si viene y difiere de la vigente bajo bloqueo, "
                    + "responde 409 library.version_stale.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "La rubrica en su version nueva"),
            @ApiResponse(responseCode = BAD_REQUEST, description = CRITERIA_RULES,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = "Docente del curso sin escritura",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = NOT_FOUND_TEXT,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CONFLICT, description = CRITERION_STALE + "; o expected_version difiere de la version vigente",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = UNPROCESSABLE, description = CRITERION_NOT_FOUND,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PutMapping("/{rubricId}")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<SavedRubricResponse> updateSavedRubric(
            @PathVariable final UUID cohortId,
            @PathVariable final UUID rubricId,
            @Valid @RequestBody final SavedRubricRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(service.update(LibraryKind.CRITERION, principal.organizationId(), cohortId, principal.id(), rubricId,
                request));
    }

    /**
     * Da de baja una rubrica.
     *
     * @param cohortId  el curso
     * @param rubricId  la rubrica
     * @param principal identidad inyectada por el filtro del gateway
     * @return 204
     */
    @Operation(summary = "Borrar una rubrica guardada",
            description = "D24 T-R4: baja logica. Sus criterios sueltos y las preguntas que la usan no cambian.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Rubrica borrada"),
            @ApiResponse(responseCode = FORBIDDEN, description = "Docente del curso sin escritura",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = NOT_FOUND_TEXT,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @DeleteMapping("/{rubricId}")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<Void> deleteSavedRubric(
            @PathVariable final UUID cohortId,
            @PathVariable final UUID rubricId,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        service.delete(LibraryKind.CRITERION, principal.organizationId(), cohortId, principal.id(), rubricId);
        return ResponseEntity.noContent().build();
    }
}
