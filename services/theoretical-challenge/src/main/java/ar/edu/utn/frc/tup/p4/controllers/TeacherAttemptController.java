package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.teacherattempts.TeacherAttemptPageResponse;
import ar.edu.utn.frc.tup.p4.dtos.teacherattempts.TeacherAttemptReviewResponse;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.services.impl.TeacherAttemptService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * D22 - Los intentos de los alumnos en un contenido del profesor, con su alumno y sus respuestas.
 *
 * <p>Reemplaza la correccion a ciegas estructural de CI-75. El profesor es el que trae el gateway, nunca uno
 * que venga en el pedido, y solo ve los intentos de sus propios contenidos dentro de su organizacion.</p>
 */
@CoursesUnavailableResponse
@RestController
@RequiredArgsConstructor
@RequestMapping(value = "${app.paths.contents}/{contentId}/attempts", produces = "application/json")
public class TeacherAttemptController {

    /** Codigo HTTP 200 OK para OpenAPI. */
    private static final String CODE_200 = "200";

    /** Codigo HTTP 400 Bad Request para OpenAPI. */
    private static final String CODE_400 = "400";

    /** Codigo HTTP 401 Unauthorized para OpenAPI. */
    private static final String CODE_401 = "401";

    /** Codigo HTTP 403 Forbidden para OpenAPI. */
    private static final String CODE_403 = "403";

    /** Codigo HTTP 404 Not Found para OpenAPI. */
    private static final String CODE_404 = "404";

    /** Tamano de pagina por defecto. */
    private static final String DEFAULT_PAGE_SIZE = "20";

    /** Descripcion de 401: falta identidad del gateway. */
    private static final String MISSING_IDENTITY = "Falta la identidad de quien llama";

    /** Descripcion de 403: quien llama no es profesor. */
    private static final String NOT_TEACHER = "Se requiere un usuario PROFESSOR";

    /** Descripcion de 404: el contenido no es del profesor. */
    private static final String NOT_OWN_CONTENT = "El contenido no existe, esta dado de baja o es de otro profesor "
            + "u otra organizacion";

    /** Los intentos del contenido. */
    private final TeacherAttemptService attempts;

    /** HU112: la organizacion de quien llama. */
    private final OrganizationGuard organizations;

    /**
     * D22 - Las entregas de un contenido propio, de la mas nueva a la mas vieja.
     *
     * @param teacher   profesor del gateway
     * @param contentId el contenido
     * @param page      la pagina, desde 0
     * @param size      el tamano de pagina, de 1 a 100
     * @return la pagina de entregas, con su alumno
     */
    @Operation(summary = "Intentos de los alumnos en un contenido propio",
            description = "D22: lista las entregas de un contenido del profesor, de la mas nueva a la mas vieja, con el "
                    + "student_id del alumno, el estado y la nota (solo con GRADED). student_id es null solo en un "
                    + "despacho del motor sin borrador. Un contenido ajeno, de otra organizacion o inexistente da 404.")
    @ApiResponses({
            @ApiResponse(responseCode = CODE_200, description = "Pagina de entregas, posiblemente vacia",
                    content = @Content(schema = @Schema(implementation = TeacherAttemptPageResponse.class))),
            @ApiResponse(responseCode = CODE_400, description = "Pagina o tamano de pagina invalidos",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_401, description = MISSING_IDENTITY,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_403, description = NOT_TEACHER,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_404, description = NOT_OWN_CONTENT,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CORRECTION_READ,
            legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR, Permissions.ADMIN})
    public ResponseEntity<TeacherAttemptPageResponse> listAttempts(
            @AuthenticationPrincipal final GatewayPrincipal teacher,
            @PathVariable final UUID contentId,
            @RequestParam(defaultValue = "0") final int page,
            @RequestParam(defaultValue = DEFAULT_PAGE_SIZE) final int size) {
        return ResponseEntity.ok(attempts.list(organizations.callerOrganization(teacher), teacher.id(), contentId,
                page, size));
    }

    /**
     * D22 - El intento de un alumno en un contenido propio, con sus respuestas, el puntaje y la clave.
     *
     * @param teacher   profesor del gateway
     * @param contentId el contenido
     * @param attemptId el intento del motor
     * @return la revision del intento
     */
    @Operation(summary = "Intento de un alumno en un contenido propio",
            description = "D22: devuelve las preguntas del intento con la respuesta congelada del alumno, el puntaje que "
                    + "haya y la clave de las objetivas, con el student_id del alumno. Las preguntas tienen la misma "
                    + "forma que la revision del alumno (HU74). Un contenido ajeno o un intento de otro contenido da 404.")
    @ApiResponses({
            @ApiResponse(responseCode = CODE_200, description = "Revision del intento",
                    content = @Content(schema = @Schema(implementation = TeacherAttemptReviewResponse.class))),
            @ApiResponse(responseCode = CODE_401, description = MISSING_IDENTITY,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_403, description = NOT_TEACHER,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CODE_404, description = NOT_OWN_CONTENT + ", o el intento no es de ese contenido",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping("/{attemptId}")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CORRECTION_READ,
            legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR, Permissions.ADMIN})
    public ResponseEntity<TeacherAttemptReviewResponse> reviewAttempt(
            @AuthenticationPrincipal final GatewayPrincipal teacher,
            @PathVariable final UUID contentId,
            @PathVariable final UUID attemptId) {
        return ResponseEntity.ok(attempts.review(organizations.callerOrganization(teacher), teacher.id(), contentId,
                attemptId));
    }
}
