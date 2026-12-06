package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.corrections.KeyTermsResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.UpdateKeyTermsRequest;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.services.KeyTermsService;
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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * llm 4.109.0 - Lo que el profesor deja para el corrector sin IA del Tema 07: los terminos clave de una pregunta
 * abierta, que ajusta mientras corrige.
 *
 * <p>Los terminos valen para todas las entregas de la pregunta en el cuestionario. Al cambiarlos, las respuestas que
 * siguen esperando al profesor vuelven a pedir la sugerencia; las que ya tienen nota no cambian.</p>
 */
@RestController
@RequiredArgsConstructor
public class CorrectorInputsController {

    /** Respuesta correcta. */
    private static final String OK = "200";
    /** Pedido invalido. */
    private static final String BAD_REQUEST = "400";
    /** Sin identidad. */
    private static final String UNAUTHORIZED = "401";
    /** No es profesor, o el cuestionario es ajeno. */
    private static final String FORBIDDEN = "403";
    /** No existe, o es de un contenido ajeno. */
    private static final String NOT_FOUND = "404";
    /** No es una pregunta abierta. */
    private static final String UNPROCESSABLE = "422";
    /** Falta la identidad de quien llama. */
    private static final String MISSING_IDENTITY = "Falta la identidad de quien llama";
    /** No existe la correccion, o es de un contenido ajeno. */
    private static final String NO_CORRECTION = "No existe la correccion, o es de un contenido ajeno";

    /** Los terminos. */
    private final KeyTermsService service;

    /** HU112: el recurso tiene que ser de la organizacion de quien llama. */
    private final OrganizationGuard organizations;

    /**
     * Los terminos clave del profesor de la pregunta de una correccion.
     *
     * @param teacher quien llama, armado por el filtro de identidad
     * @param id      la correccion
     * @return 200 con los terminos; vacia si los elige el Tema 07
     */
    @Operation(summary = "Terminos clave de una pregunta abierta",
            description = "Los terminos, con sus sinonimos, que el profesor dejo para el corrector sin IA del Tema 07 "
                    + "en la pregunta de esta correccion. Valen para todas sus entregas en el cuestionario. Vacia si el "
                    + "Tema 07 los elige solo (llm 4.109.0).")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "Los terminos de la pregunta",
                    content = @Content(schema = @Schema(implementation = KeyTermsResponse.class))),
            @ApiResponse(responseCode = UNAUTHORIZED, description = MISSING_IDENTITY,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = "Quien llama no corrige el cuestionario",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = NO_CORRECTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = UNPROCESSABLE, description = "La pregunta no es abierta",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping("${app.paths.corrections}/{id}/key-terms")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CORRECTION_READ, legacyRoles = Permissions.PROFESSOR)
    public ResponseEntity<KeyTermsResponse> keyTerms(
            @AuthenticationPrincipal final GatewayPrincipal teacher,
            @Parameter(description = "La correccion") @PathVariable final UUID id) {
        organizations.requireCorrection(teacher, id);
        return ResponseEntity.ok(service.read(teacher.id(), id));
    }

    /**
     * Reemplaza los terminos clave de la pregunta de una correccion.
     *
     * @param teacher quien llama, armado por el filtro de identidad
     * @param id      la correccion desde la que los cambia
     * @param request los terminos; vacia vuelve a los del Tema 07
     * @return 200 con los terminos guardados y cuantas respuestas vuelven a pedir la sugerencia
     */
    @Operation(summary = "Ajustar los terminos clave de una pregunta abierta",
            description = "Reemplaza los terminos, con sus sinonimos, que usa el corrector sin IA del Tema 07 en la "
                    + "pregunta de esta correccion, para todas sus entregas en el cuestionario, y los guarda tambien en "
                    + "la pregunta del banco para el proximo cuestionario. Las respuestas que siguen esperando al "
                    + "profesor (sin nota y sin vencer) vuelven a pedir la sugerencia; las que tienen nota no cambian. "
                    + "Una lista vacia vuelve a los terminos que elige el Tema 07 (llm 4.109.0).")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "Los terminos guardados",
                    content = @Content(schema = @Schema(implementation = KeyTermsResponse.class))),
            @ApiResponse(responseCode = BAD_REQUEST, description = "Falta key_terms, un termino vacio o demasiado "
                    + "largo, mas de 50 terminos o mas de 10 sinonimos por termino",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = UNAUTHORIZED, description = MISSING_IDENTITY,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = "Quien llama no corrige el cuestionario",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = NO_CORRECTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = UNPROCESSABLE, description = "La pregunta no es abierta",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PutMapping("${app.paths.corrections}/{id}/key-terms")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CORRECTION_WRITE, legacyRoles = Permissions.PROFESSOR)
    public ResponseEntity<KeyTermsResponse> replaceKeyTerms(
            @AuthenticationPrincipal final GatewayPrincipal teacher,
            @Parameter(description = "La correccion") @PathVariable final UUID id,
            @Valid @RequestBody final UpdateKeyTermsRequest request) {
        organizations.requireCorrection(teacher, id);
        return ResponseEntity.ok(service.replace(teacher.id(), id, request.keyTerms()));
    }
}
