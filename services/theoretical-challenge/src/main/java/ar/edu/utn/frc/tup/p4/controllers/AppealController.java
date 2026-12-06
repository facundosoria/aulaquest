package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.appeals.PendingAppealCountResponse;
import ar.edu.utn.frc.tup.p4.dtos.appeals.PendingAppealResponse;
import ar.edu.utn.frc.tup.p4.dtos.appeals.ResolveAppealRequest;
import ar.edu.utn.frc.tup.p4.dtos.appeals.ResolvedAppealResponse;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.services.GradeAppealService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

/**
 * HU122 - La bandeja de apelaciones del docente, junto a su cola de correccion.
 *
 * <p>El docente es el que trae el gateway. La bandeja solo tiene apelaciones de sus contenidos y no
 * identifica al alumno ni al intento (HU56, CI-75).</p>
 */
@CoursesUnavailableResponse
@RestController
@RequiredArgsConstructor
@RequestMapping(value = "${app.paths.corrections}/appeals", produces = "application/json")
public class AppealController {

    /** Codigo 200 para OpenAPI. */
    private static final String OK = "200";

    /** Codigo 403 para OpenAPI. */
    private static final String FORBIDDEN = "403";

    /** Descripcion del 403. */
    private static final String NOT_A_PROFESSOR = "Quien llama no es profesor";

    /** Las apelaciones. */
    private final GradeAppealService appeals;

    /** HU112: the caller's organization. */
    private final OrganizationGuard organizations;

    /**
     * Las apelaciones pendientes de los contenidos del docente.
     *
     * @param teacher el docente del gateway
     * @param cohortId curso opcional
     * @param challengeId desafio opcional: las de todas sus versiones
     * @param page pagina opcional, base 0
     * @param size tamano de pagina opcional
     * @return 200 con las pendientes, enteras o paginadas, posiblemente vacias
     */
    @GetMapping
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CORRECTION_READ,
            legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR, Permissions.ADMIN})
    @Operation(summary = "Apelaciones pendientes del profesor",
            description = "HU122. Las apelaciones pendientes de los contenidos del profesor, de la mas vieja a la mas "
                    + "nueva, con la respuesta del alumno, el puntaje apelado, la sugerencia original del Tema 07 si "
                    + "hubo y el motivo. No identifica al alumno ni al intento (HU56). Opcionalmente acotadas a todas las "
                    + "versiones de un desafio (challenge_id). Con page o size la respuesta va paginada.")
    @ApiResponse(responseCode = OK, description = "Las pendientes: la lista entera, o una pagina si se pidio page o size",
            content = @Content(schema = @Schema(oneOf = {PendingAppealResponse[].class, PageResponseDto.class})))
    @ApiResponse(responseCode = "400", description = "cohortId o challenge_id con formato invalido, o paginacion invalida",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = FORBIDDEN, description = NOT_A_PROFESSOR,
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<Object> pending(@AuthenticationPrincipal final GatewayPrincipal teacher,
            @RequestParam(required = false) final UUID cohortId,
            @Parameter(description = "ID del desafio para acotar a las apelaciones de todas sus versiones")
            @RequestParam(name = "challenge_id", required = false) final UUID challengeId,
            @Parameter(description = OptionalPaging.PAGE_DOC) @RequestParam(required = false) final Integer page,
            @Parameter(description = OptionalPaging.SIZE_DOC) @RequestParam(required = false) final Integer size) {
        return ResponseEntity.ok(OptionalPaging.listOrPage(appeals.pending(organizations.callerOrganization(teacher),
                teacher.id(), cohortId, challengeId), page, size));
    }

    /**
     * Cuantas apelaciones esperan al docente.
     *
     * @param teacher   el docente del gateway
     * @param cohortId curso opcional
     * @param contentId el cuestionario opcional para acotar el conteo
     * @param challengeId el desafio opcional: cuenta todas sus versiones
     * @return 200 con la cantidad
     */
    @GetMapping("/count")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CORRECTION_READ,
            legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR, Permissions.ADMIN})
    @Operation(summary = "Cantidad de apelaciones pendientes del profesor",
            description = "HU122. Para el contador del menu, igual al de correcciones pendientes. "
                    + "Opcionalmente acotado a un cuestionario (content_id) o a todas las versiones de un desafio "
                    + "(challenge_id), no a los dos.")
    @ApiResponse(responseCode = OK, description = "La cantidad")
    @ApiResponse(responseCode = "400", description = "content_id o challenge_id con formato invalido, o los dos juntos",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = FORBIDDEN, description = NOT_A_PROFESSOR,
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<PendingAppealCountResponse> count(
            @AuthenticationPrincipal final GatewayPrincipal teacher,
            @RequestParam(required = false) final UUID cohortId,
            @Parameter(description = "ID del cuestionario para acotar las apelaciones pendientes")
            @RequestParam(name = "content_id", required = false) final UUID contentId,
            @Parameter(description = "ID del desafio para contar las apelaciones de todas sus versiones")
            @RequestParam(name = "challenge_id", required = false) final UUID challengeId) {
        // Nada asegura que el contenido sea de ese desafio: elegir uno en silencio contaria otra cosa.
        if (contentId != null && challengeId != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "content_id y challenge_id no van juntos");
        }
        return ResponseEntity.ok(appeals.pendingCount(organizations.callerOrganization(teacher), teacher.id(),
                contentId, cohortId, challengeId));
    }

    /**
     * Resuelve una apelacion.
     *
     * @param teacher  el docente del gateway
     * @param appealId la apelacion
     * @param request  la decision, el puntaje y la respuesta
     * @return 200 con la apelacion resuelta
     */
    @PostMapping(value = "/{appealId}/resolve", consumes = "application/json")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CORRECTION_WRITE, legacyRoles = Permissions.PROFESSOR)
    @Operation(summary = "Resolver una apelacion",
            description = "HU122. UPHELD mantiene la nota; MODIFIED la cambia al puntaje indicado (sobre 100). La "
                    + "respuesta es obligatoria (5 a 2000 caracteres) y al modificar queda como motivo de la "
                    + "recorreccion (HU34). Si el motor ya tiene la nota y el total cambia, se emite "
                    + "CHALLENGE_GRADE_RECTIFIED (HU54). Rigen las reglas de la recorreccion: una entrega vencida "
                    + "no se modifica (HU82).")
    @ApiResponse(responseCode = OK, description = "Apelacion resuelta")
    @ApiResponse(responseCode = "400", description = "Falta la decision o la respuesta, el puntaje falta con MODIFIED, "
            + "sobra con UPHELD, no cambia o supera lo que vale la pregunta",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = FORBIDDEN, description = NOT_A_PROFESSOR,
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = "404", description = "No existe la apelacion o es de un contenido ajeno",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    @ApiResponse(responseCode = "409", description = "La apelacion ya fue resuelta (THEORY_APPEAL_ALREADY_RESOLVED) o "
            + "vencio el plazo de correccion de la entrega (HU82)",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<ResolvedAppealResponse> resolve(@AuthenticationPrincipal final GatewayPrincipal teacher,
                                                          @PathVariable final UUID appealId,
                                                          @Valid @RequestBody final ResolveAppealRequest request) {
        return ResponseEntity.ok(appeals.resolve(organizations.callerOrganization(teacher), teacher.id(), appealId, request));
    }
}
