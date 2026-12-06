package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.courses.CohortSummaryResponse;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.services.CohortSummaryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Issue #169 (T04 del Backoffice) - El resumen de Teoricos de una cohorte, para un bloque del Resumen de cohorte del
 * front ({@code /courses/:cohortId/dashboard}). Backoffice arma el widget; el contrato esta en la issue #169.
 */
@CoursesUnavailableResponse
@RestController
@RequiredArgsConstructor
@RequestMapping(value = "${app.endpoints.cohort-summary}", produces = MediaType.APPLICATION_JSON_VALUE)
public class CohortSummaryController {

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

    /** El resumen. */
    private final CohortSummaryService summaries;

    /** HU112: la organizacion de quien llama. */
    private final OrganizationGuard organizations;

    /**
     * El resumen de Teoricos de la cohorte.
     *
     * @param caller   quien llama, armado por el filtro de identidad
     * @param cohortId la cohorte, con el id de Cursos
     * @return 200 con el resumen
     */
    @Operation(
            summary = "Resumen de Teoricos de una cohorte",
            description = "Issue #169 (T04): las respuestas abiertas que esperan nota y las apelaciones sin resolver de "
                    + "la cohorte, para el Resumen de cohorte. Solo agregados, sin identidades, acotados a la "
                    + "organizacion de quien llama. status es NO_DATA si la cohorte no tiene contenidos ni entregas "
                    + "teoricas (los conteos van en null) y OK en cualquier otro caso, aunque todo sea cero. "
                    + "pending_answers.total usa el mismo criterio que la cola de correccion: abiertas, sin nota y sin "
                    + "vencer. due_soon cuenta las que salen de la cola en las proximas 48 h (configurable), con el "
                    + "mismo corte que la cola: finalize_at si el profesor tiene plazo propio (HU96), si no "
                    + "correction_due_at (HU82); 0 sin pendientes, null si ninguna pendiente tiene plazo. "
                    + "oldest_submitted_at es la hora de entrega del motor (HU102). No es el "
                    + "pending_correction de Engine ni el aviso de la bandeja del profesor. Lee un docente de la cohorte "
                    + "(PROFESSOR, PROFESSOR_READ_ONLY o GESTOR asignado) o un ADMIN o GESTOR de la organizacion; "
                    + "todos pasan por Cursos para validar la cohorte. Una cohorte archivada responde igual.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "El resumen de la cohorte",
                    content = @Content(schema = @Schema(implementation = CohortSummaryResponse.class))),
            @ApiResponse(responseCode = BAD_REQUEST, description = "El id de la cohorte no es un UUID",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = UNAUTHORIZED, description = "Falta la identidad de quien llama",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = "Sin theoretical-challenge.correction.read, o docente de "
                    + "la organizacion que no pertenece a la cohorte",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = "La cohorte no existe o es de otra organizacion: el "
                    + "mismo cuerpo en los dos casos",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CORRECTION_READ,
            legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR, Permissions.ADMIN})
    public ResponseEntity<CohortSummaryResponse> summary(
            @AuthenticationPrincipal final GatewayPrincipal caller,
            @Parameter(description = "La cohorte, con el id de Cursos (course_cohort_id)")
            @PathVariable final UUID cohortId) {
        return ResponseEntity.ok(summaries.summarize(organizations.callerOrganization(caller), cohortId, caller.id()));
    }
}
