package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.courses.SubmissionsSummaryResponse;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.security.PermissionCheck;
import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.services.SubmissionsSummaryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

/**
 * Resumen de entregas de un curso para la pagina Entregas del front: por desafio, las apelaciones pendientes y las
 * entregas con alertas de integridad abiertas, en una sola respuesta.
 */
@CoursesUnavailableResponse
@RestController
@RequiredArgsConstructor
@RequestMapping(value = "${app.endpoints.submissions-summary}", produces = MediaType.APPLICATION_JSON_VALUE)
public class SubmissionsSummaryController {

    /** Codigo HTTP 200 OK para OpenAPI. */
    private static final String OK = "200";

    /** Codigo HTTP 400 Bad Request para OpenAPI. */
    private static final String BAD_REQUEST = "400";

    /** Codigo HTTP 401 Unauthorized para OpenAPI. */
    private static final String UNAUTHORIZED = "401";

    /** Codigo HTTP 403 Forbidden para OpenAPI. */
    private static final String FORBIDDEN = "403";

    /** Codigo HTTP 404 Not Found para OpenAPI. */
    private static final String NOT_FOUND = "404";

    /** Solo agregados, pero de un curso: no se guarda en caches intermedias. */
    private static final String CACHE_CONTROL = "private, no-store";

    /** Desafios por pagina como maximo, el mismo tope que la revision de integridad. */
    private static final int MAX_PAGE_SIZE = 100;

    /** El resumen. */
    private final SubmissionsSummaryService summaries;

    /** HU112: la organizacion de quien llama. */
    private final OrganizationGuard organizations;

    /** Si quien llama puede ver integridad, sin fallar. */
    private final PermissionCheck permissionCheck;

    /**
     * El resumen de entregas del curso.
     *
     * @param caller   quien llama, armado por el filtro de identidad
     * @param cohortId la cohorte, con el id de Cursos
     * @param page     pagina de desafios, base 0
     * @param size     desafios por pagina
     * @return 200 con los totales del curso y la pagina de desafios
     */
    @Operation(
            summary = "Resumen de entregas de un curso",
            description = "Por desafio: las apelaciones pendientes (el criterio de la bandeja de apelaciones) y las "
                    + "entregas con alguna alerta de integridad abierta (el criterio de la revision de integridad). "
                    + "No trae los pendientes de correccion: el front los toma de la matriz de Engine. "
                    + "Solo aparecen los desafios con algo que contar; los contenidos sin desafio van "
                    + "en una fila con challenge_id nulo. totals suma todas las paginas. open_alerts va nulo si quien "
                    + "llama no tiene theoretical-challenge.integrity.read. Lee un docente de la cohorte o un ADMIN o "
                    + "GESTOR de la organizacion, validado contra Cursos, como el resumen de cohorte.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "El resumen del curso",
                    content = @Content(schema = @Schema(implementation = SubmissionsSummaryResponse.class))),
            @ApiResponse(responseCode = BAD_REQUEST, description = "El id de la cohorte no es un UUID o la paginacion "
                    + "no es valida", content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = UNAUTHORIZED, description = "Falta la identidad de quien llama",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = "Sin theoretical-challenge.correction.read, o docente de "
                    + "la organizacion que no pertenece a la cohorte",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = "La cohorte no existe o es de otra organizacion",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CORRECTION_READ,
            legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR, Permissions.ADMIN})
    public ResponseEntity<SubmissionsSummaryResponse> summary(
            @AuthenticationPrincipal final GatewayPrincipal caller,
            @Parameter(description = "La cohorte, con el id de Cursos (course_cohort_id)")
            @PathVariable final UUID cohortId,
            @Parameter(description = "Pagina de desafios, desde 0") @RequestParam(defaultValue = "0") final int page,
            @Parameter(description = "Desafios por pagina, de 1 a 100") @RequestParam(defaultValue = "20") final int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "la paginacion del resumen de entregas no es valida");
        }
        final boolean withAlerts = permissionCheck.holds(Permissions.INTEGRITY_READ,
                Permissions.PROFESSOR, Permissions.GESTOR, Permissions.ADMIN);
        return ResponseEntity.ok().header("Cache-Control", CACHE_CONTROL)
                .body(summaries.summarize(organizations.callerOrganization(caller), cohortId, caller.id(), withAlerts,
                        page, size));
    }
}
