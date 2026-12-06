package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.contents.QuizDraftResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.QuizDraftSummary;
import ar.edu.utn.frc.tup.p4.dtos.contents.SaveQuizDraftRequest;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.services.QuizDraftService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Borrador del creador de desafios teoricos: el profesor guarda el cuestionario que esta armando.
 *
 * <p>Tiene uno por profesor y por curso, asi que los borradores de cursos distintos no se mezclan: el curso va en la
 * ruta y el profesor sale del GatewayPrincipal, asi que no se puede tocar el borrador de otro.</p>
 */
@RestController
@RequestMapping("${app.endpoints.quiz-drafts}")
@RequiredArgsConstructor
public class QuizDraftController {

    /** El borrador cambia con cada guardado: ni el navegador ni un proxy lo guardan. */
    private static final String NO_STORE = "no-store";
    /** Codigos que repiten las anotaciones de la documentacion. */
    private static final String OK = "200";
    /** Contenido demasiado grande. */
    private static final String BAD_REQUEST = "400";
    /** El profesor no tiene borrador para ese curso. */
    private static final String NOT_FOUND = "404";
    /** Otro pedido creo, guardo o borro el borrador en el medio. */
    private static final String CONFLICT = "409";
    /** Descripcion del 409, igual en el guardado y en la baja. */
    private static final String CONFLICT_DESCRIPTION = "Otro pedido cambio el borrador al mismo tiempo; "
            + "releer y reintentar";

    /** Servicio de borradores. */
    private final QuizDraftService quizDrafts;

    /**
     * El borrador del profesor para un curso, con su contenido.
     *
     * @param cohortId  el curso del desafio
     * @param principal identidad inyectada por el filtro del gateway
     * @return 200 OK con el borrador, sin cache
     */
    @Operation(summary = "Leer el borrador del creador de desafios de un curso",
            description = "El borrador del profesor para ese curso, con su cuestionario completo, para ofrecer "
                    + "recuperarlo al volver al creador. Cada curso tiene el suyo.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "El borrador"),
            @ApiResponse(responseCode = NOT_FOUND, description = "El profesor no tiene borrador para ese curso",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CONTENT_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<QuizDraftResponse> get(@PathVariable final UUID cohortId,
                                                 @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, NO_STORE)
                .body(quizDrafts.get(principal.organizationId(), principal.id(), cohortId));
    }

    /**
     * Crea el borrador del profesor para un curso o reemplaza el que tiene.
     *
     * @param cohortId  el curso del desafio
     * @param request   el cuestionario completo
     * @param principal identidad inyectada por el filtro del gateway
     * @return 200 OK con el resumen guardado, sin cache
     */
    @Operation(summary = "Guardar el borrador del creador de desafios de un curso",
            description = "El profesor tiene un borrador por curso: lo crea si no tiene o lo reemplaza con lo "
                    + "ultimo. Se actualiza en cada guardado y solo se borra al crear el desafio de ese curso. El "
                    + "contenido es JSON libre y el back solo valida su tamano.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "Borrador guardado"),
            @ApiResponse(responseCode = BAD_REQUEST, description = "El contenido supera el tamano maximo",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CONFLICT, description = CONFLICT_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PutMapping
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CONTENT_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<QuizDraftSummary> save(@PathVariable final UUID cohortId,
                                                 @Valid @RequestBody final SaveQuizDraftRequest request,
                                                 @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, NO_STORE)
                .body(quizDrafts.save(principal.organizationId(), principal.id(), cohortId, request.content()));
    }

    /**
     * Da de baja el borrador del profesor para un curso, al crear el desafio.
     *
     * @param cohortId  el curso del desafio
     * @param principal identidad inyectada por el filtro del gateway
     * @return 204 No Content
     */
    @Operation(summary = "Borrar el borrador del creador de desafios de un curso",
            description = "Baja logica del borrador del profesor: es el ultimo paso de crear el desafio y deja libre "
                    + "el lugar para el proximo borrador.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Borrador borrado"),
            @ApiResponse(responseCode = NOT_FOUND, description = "El profesor no tiene borrador para ese curso",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CONFLICT, description = CONFLICT_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @DeleteMapping
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CONTENT_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<Void> delete(@PathVariable final UUID cohortId,
                                       @AuthenticationPrincipal final GatewayPrincipal principal) {
        quizDrafts.delete(principal.organizationId(), principal.id(), cohortId);
        return ResponseEntity.noContent().build();
    }
}
