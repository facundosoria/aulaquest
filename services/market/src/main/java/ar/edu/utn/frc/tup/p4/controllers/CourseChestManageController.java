package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.CallerOrganization;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.configs.OpenApiExamples;
import ar.edu.utn.frc.tup.p4.configs.ServiceCallerGuard;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.models.ChestLimits;
import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.ChestManageService;
import ar.edu.utn.frc.tup.p4.services.ChestQueryService;
import ar.edu.utn.frc.tup.p4.services.impl.ChestAccessGate;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.UUID;

/**
 * Chest management endpoints for the professor of a course (US-12002 T06,
 * DEC-031, DEC-032, DEC-035): create, edit, publish or reactivate, deactivate,
 * discard, read and list. The controller authorizes every call with
 * {@link ChestAccessGate} before the service opens its transaction, so the
 * Cursos calls never hold a database connection: an ADMIN skips the course
 * assignment and anyone else must be a professor of the course (write access
 * to change, read access to read).
 */
@RestController
@RequestMapping("${app.api.private-path:/api/market}/courses/{courseId}/chests")
@RequiredArgsConstructor
@Tag(name = "Professor Chest Management",
        description = "Gestión de cofres del curso por parte del docente (US-12002)")
@SuppressWarnings("PMD.AvoidDuplicateLiterals") // legacyRoles repeats the role names of the plan table
public class CourseChestManageController {

    /** JSON media type, reused across response documentation. */
    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;

    /** RFC 9457 problem+json media type, reused across error documentation. */
    private static final String PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON_VALUE;

    /** HTTP 200 OK response code. */
    private static final String OK_CODE = "200";

    /** HTTP 400 Bad Request response code. */
    private static final String BAD_REQUEST_CODE = "400";

    /** HTTP 401 Unauthorized response code. */
    private static final String UNAUTHORIZED_CODE = "401";

    /** HTTP 403 Forbidden response code. */
    private static final String FORBIDDEN_CODE = "403";

    /** HTTP 404 Not Found response code. */
    private static final String NOT_FOUND_CODE = "404";

    /** HTTP 409 Conflict response code. */
    private static final String CONFLICT_CODE = "409";

    /** HTTP 503 Service Unavailable response code. */
    private static final String UNAVAILABLE_CODE = "503";

    /** Description of the courseId path variable. */
    private static final String COURSE_ID_DESCRIPTION = "Identificador del curso-cohorte";

    /** Example of the courseId path variable. */
    private static final String COURSE_ID_EXAMPLE = "COURSE_PROG4_2026";

    /** Description of the chestId path variable. */
    private static final String CHEST_ID_DESCRIPTION = "Identificador del cofre";

    /** Example of the chestId path variable. */
    private static final String CHEST_ID_EXAMPLE = "1";

    /** Description of the search query parameter of the list. */
    private static final String SEARCH_DESCRIPTION = "Busca en el nombre, como parte del texto, sin distinguir "
            + "mayúsculas ni acentos (á, é, í, ó, ú, ü; la ñ no es n). Se combina con status y el paginado. "
            + "Vacío o solo espacios es sin filtro; se ignoran los espacios de los extremos.";

    /** Description of the X-User-Id header. */
    private static final String USER_ID_DESCRIPTION = "ID del docente que opera desde el Gateway";

    /** Example of the X-User-Id header. */
    private static final String USER_ID_EXAMPLE = "96c411a8-145b-4fcb-a983-186ed92d534e";

    /** Name of the market disabled example. */
    private static final String MARKET_DISABLED_EXAMPLE = "Mercado deshabilitado";

    /** Name of the read-only professor example. */
    private static final String READ_ONLY_EXAMPLE = "Docente de solo lectura";

    /** Description of the 401 response. */
    private static final String UNAUTHORIZED_DESCRIPTION = "La petición no trae identidad validada por el Gateway";

    /** Description of the 403 response of the writes. */
    private static final String FORBIDDEN_WRITE_DESCRIPTION = "No es ADMIN ni docente asignado al curso con permiso "
            + "de escritura, o el mercado del curso no está habilitado (COURSE_MARKET_DISABLED)";

    /** Description of the 403 response of the reads. */
    private static final String FORBIDDEN_READ_DESCRIPTION = "No es ADMIN ni docente asignado al curso, "
            + "o el mercado del curso no está habilitado (COURSE_MARKET_DISABLED)";

    /** Description of the 404 response. */
    private static final String NOT_FOUND_DESCRIPTION =
            "El cofre no existe, pertenece a otro curso o fue descartado (chest-not-found)";

    /** Description of the 503 response. */
    private static final String UNAVAILABLE_DESCRIPTION =
            "El servicio de cursos no está disponible (course-service-unavailable)";

    /** Description of the 400 of an operation without body. */
    private static final String MISSING_USER_DESCRIPTION = "Falta la cabecera X-User-Id (missing-header)";

    /** Description of the 409 of a lifecycle action in the wrong state. */
    private static final String STATE_CONFLICT_DESCRIPTION =
            "El cofre no está en un estado que permita la acción (chest-state-conflict)";

    /** Shared part of the create and edit descriptions: the body and its 400s. */
    private static final String BODY_NOTES = " El cuerpo es estricto: un campo desconocido o un entero no exacto "
            + "(por ejemplo 100.5) dan 400 con el campo. Las reglas de negocio dan 400 chest-invalid-parameters con "
            + "todos los errores juntos. Los avisos no bloquean: vuelven en warnings, y en los avisos de peso "
            + "(EMPTY_RARITY_WITH_WEIGHT) el campo rarity indica la rareza.";

    /** Description of the 400 of create and edit. */
    private static final String BODY_BAD_REQUEST_DESCRIPTION = "Cuerpo inválido (validation-error, "
            + "malformed-request-body), reglas del cofre (chest-invalid-parameters) o falta X-User-Id";

    /** Management of the chests. */
    private final ChestManageService manageService;

    /** Reading of the chests. */
    private final ChestQueryService queryService;

    /** Authorization against Cursos, outside the service transactions. */
    private final ChestAccessGate accessGate;

    /**
     * Creates a draft chest of the course.
     *
     * @param organizationId organization of the caller
     * @param courseId course of the chest
     * @param request chest and prizes
     * @param userId professor from the Gateway
     * @param authentication gateway principal
     * @return 201 with the chest
     */
    @Operation(summary = "Crear un cofre en borrador",
            description = "Crea el cofre en DRAFT copiando la configuración de cada oferta, sin descontar stock "
                    + "(DEC-032). La version del cuerpo se ignora." + BODY_NOTES)
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Cofre creado en borrador",
                    content = @Content(mediaType = JSON, schema = @Schema(implementation = ChestResponseDto.class))),
            @ApiResponse(responseCode = BAD_REQUEST_CODE, description = BODY_BAD_REQUEST_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                            ref = OpenApiExamples.BAD_REQUEST_400_REF),
                                    @ExampleObject(name = OpenApiExamples.CHEST_INVALID_PARAMETERS_400,
                                            ref = OpenApiExamples.CHEST_INVALID_PARAMETERS_400_REF)})),
            @ApiResponse(responseCode = UNAUTHORIZED_CODE, description = UNAUTHORIZED_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))),
            @ApiResponse(responseCode = FORBIDDEN_CODE, description = FORBIDDEN_WRITE_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.PROFESSOR_NOT_ASSIGNED_403,
                                            ref = OpenApiExamples.PROFESSOR_NOT_ASSIGNED_403_REF),
                                    @ExampleObject(name = READ_ONLY_EXAMPLE,
                                            ref = OpenApiExamples.PROFESSOR_READ_ONLY_403_REF),
                                    @ExampleObject(name = MARKET_DISABLED_EXAMPLE,
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)})),
            @ApiResponse(responseCode = UNAVAILABLE_CODE, description = UNAVAILABLE_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF)))
    })
    @RequirePermission(value = MarketPermissions.CHEST_WRITE, legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @PostMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ChestResponseDto> createChest(
            @CallerOrganization UUID organizationId,
            @Parameter(description = COURSE_ID_DESCRIPTION, required = true, example = COURSE_ID_EXAMPLE)
            @PathVariable String courseId,
            @Valid @RequestBody ChestRequestDto request,
            @Parameter(description = USER_ID_DESCRIPTION, required = true, example = USER_ID_EXAMPLE)
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            Authentication authentication) {
        authorize(courseId, userId, authentication, CourseAccessLevel.WRITE);
        return ResponseEntity.status(HttpStatus.CREATED).body(manageService.create(organizationId, courseId, userId, request));
    }

    /**
     * Replaces a chest with the request (complete PUT).
     *
     * @param organizationId organization of the caller
     * @param courseId course of the chest
     * @param chestId chest to edit
     * @param request complete chest with the version read before editing
     * @param userId professor from the Gateway
     * @param authentication gateway principal
     * @return the edited chest with its new version
     */
    @Operation(summary = "Editar un cofre (PUT completo)",
            description = "Reemplaza el cofre con el cuerpo y exige la version leída antes de editar (400 en "
                    + "version si falta, 409 chest-version-conflict si no coincide, con currentVersion cuando la version "
                    + "enviada está desactualizada). El PUT es "
                    + "completo: omitir show_probabilities, purchase_limit o rarity_weights los vuelve al valor por "
                    + "defecto (probabilidades visibles, sin límite, pesos 60/25/12/3); en un cofre publicado con "
                    + "pesos propios, omitir rarity_weights da 409. En un cofre PUBLISHED o DEACTIVATED solo se "
                    + "editan nombre, descripción, precio, show_probabilities y el límite; cambiar pesos o premios "
                    + "da 409 chest-state-conflict con el campo. Los premios de la misma oferta conservan su "
                    + "copia." + BODY_NOTES)
    @ApiResponses({
            @ApiResponse(responseCode = OK_CODE, description = "Cofre editado",
                    content = @Content(mediaType = JSON, schema = @Schema(implementation = ChestResponseDto.class))),
            @ApiResponse(responseCode = BAD_REQUEST_CODE, description = BODY_BAD_REQUEST_DESCRIPTION
                    + " o falta version",
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                            ref = OpenApiExamples.BAD_REQUEST_400_REF),
                                    @ExampleObject(name = OpenApiExamples.CHEST_INVALID_PARAMETERS_400,
                                            ref = OpenApiExamples.CHEST_INVALID_PARAMETERS_400_REF)})),
            @ApiResponse(responseCode = UNAUTHORIZED_CODE, description = UNAUTHORIZED_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))),
            @ApiResponse(responseCode = FORBIDDEN_CODE, description = FORBIDDEN_WRITE_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.PROFESSOR_NOT_ASSIGNED_403,
                                            ref = OpenApiExamples.PROFESSOR_NOT_ASSIGNED_403_REF),
                                    @ExampleObject(name = READ_ONLY_EXAMPLE,
                                            ref = OpenApiExamples.PROFESSOR_READ_ONLY_403_REF),
                                    @ExampleObject(name = MARKET_DISABLED_EXAMPLE,
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)})),
            @ApiResponse(responseCode = NOT_FOUND_CODE, description = NOT_FOUND_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.CHEST_NOT_FOUND_404,
                                    ref = OpenApiExamples.CHEST_NOT_FOUND_404_REF))),
            @ApiResponse(responseCode = CONFLICT_CODE, description = "Pesos o premios cambiados en un cofre "
                    + "publicado o desactivado (chest-state-conflict) o versión desactualizada "
                    + "(chest-version-conflict)",
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.CHEST_STATE_CONFLICT_409,
                                            ref = OpenApiExamples.CHEST_STATE_CONFLICT_409_REF),
                                    @ExampleObject(name = OpenApiExamples.CHEST_VERSION_CONFLICT_409,
                                            ref = OpenApiExamples.CHEST_VERSION_CONFLICT_409_REF)})),
            @ApiResponse(responseCode = UNAVAILABLE_CODE, description = UNAVAILABLE_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF)))
    })
    @RequirePermission(value = MarketPermissions.CHEST_WRITE, legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @PutMapping(value = "/{chestId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ChestResponseDto> updateChest(
            @CallerOrganization UUID organizationId,
            @Parameter(description = COURSE_ID_DESCRIPTION, required = true, example = COURSE_ID_EXAMPLE)
            @PathVariable String courseId,
            @Parameter(description = CHEST_ID_DESCRIPTION, required = true, example = CHEST_ID_EXAMPLE)
            @PathVariable Long chestId,
            @Valid @RequestBody ChestRequestDto request,
            @Parameter(description = USER_ID_DESCRIPTION, required = true, example = USER_ID_EXAMPLE)
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            Authentication authentication) {
        authorize(courseId, userId, authentication, CourseAccessLevel.WRITE);
        return ResponseEntity.ok(manageService.update(organizationId, courseId, chestId, request));
    }

    /**
     * Publishes a draft or reactivates a deactivated chest.
     *
     * @param organizationId organization of the caller
     * @param courseId course of the chest
     * @param chestId chest to publish
     * @param userId professor from the Gateway
     * @param authentication gateway principal
     * @return the published chest
     */
    @Operation(summary = "Publicar o reactivar un cofre",
            description = "Pasa a PUBLISHED un cofre en DRAFT o DEACTIVATED si se puede sortear: al menos un "
                    + "premio y alguna rareza con peso y premios (si no, 400 chest-invalid-parameters). Los avisos "
                    + "vuelven en la respuesta y no bloquean.")
    @ApiResponses({
            @ApiResponse(responseCode = OK_CODE, description = "Cofre publicado",
                    content = @Content(mediaType = JSON, schema = @Schema(implementation = ChestResponseDto.class))),
            @ApiResponse(responseCode = BAD_REQUEST_CODE,
                    description = "El cofre no se puede sortear (chest-invalid-parameters) o falta X-User-Id",
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                            ref = OpenApiExamples.BAD_REQUEST_400_REF),
                                    @ExampleObject(name = OpenApiExamples.CHEST_INVALID_PARAMETERS_400,
                                            ref = OpenApiExamples.CHEST_INVALID_PARAMETERS_400_REF)})),
            @ApiResponse(responseCode = UNAUTHORIZED_CODE, description = UNAUTHORIZED_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))),
            @ApiResponse(responseCode = FORBIDDEN_CODE, description = FORBIDDEN_WRITE_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.PROFESSOR_NOT_ASSIGNED_403,
                                            ref = OpenApiExamples.PROFESSOR_NOT_ASSIGNED_403_REF),
                                    @ExampleObject(name = READ_ONLY_EXAMPLE,
                                            ref = OpenApiExamples.PROFESSOR_READ_ONLY_403_REF),
                                    @ExampleObject(name = MARKET_DISABLED_EXAMPLE,
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)})),
            @ApiResponse(responseCode = NOT_FOUND_CODE, description = NOT_FOUND_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.CHEST_NOT_FOUND_404,
                                    ref = OpenApiExamples.CHEST_NOT_FOUND_404_REF))),
            @ApiResponse(responseCode = CONFLICT_CODE, description = STATE_CONFLICT_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.CHEST_STATE_CONFLICT_409,
                                    ref = OpenApiExamples.CHEST_STATE_CONFLICT_409_REF))),
            @ApiResponse(responseCode = UNAVAILABLE_CODE, description = UNAVAILABLE_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF)))
    })
    @RequirePermission(value = MarketPermissions.CHEST_WRITE, legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @PostMapping(value = "/{chestId}/publish", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ChestResponseDto> publishChest(
            @CallerOrganization UUID organizationId,
            @Parameter(description = COURSE_ID_DESCRIPTION, required = true, example = COURSE_ID_EXAMPLE)
            @PathVariable String courseId,
            @Parameter(description = CHEST_ID_DESCRIPTION, required = true, example = CHEST_ID_EXAMPLE)
            @PathVariable Long chestId,
            @Parameter(description = USER_ID_DESCRIPTION, required = true, example = USER_ID_EXAMPLE)
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            Authentication authentication) {
        authorize(courseId, userId, authentication, CourseAccessLevel.WRITE);
        return ResponseEntity.ok(manageService.publish(organizationId, courseId, chestId));
    }

    /**
     * Deactivates a published chest.
     *
     * @param organizationId organization of the caller
     * @param courseId course of the chest
     * @param chestId chest to deactivate
     * @param userId professor from the Gateway
     * @param authentication gateway principal
     * @return the deactivated chest
     */
    @Operation(summary = "Desactivar un cofre publicado",
            description = "Pasa un cofre PUBLISHED a DEACTIVATED; sus premios no cambian. Se reactiva con publish.")
    @ApiResponses({
            @ApiResponse(responseCode = OK_CODE, description = "Cofre desactivado",
                    content = @Content(mediaType = JSON, schema = @Schema(implementation = ChestResponseDto.class))),
            @ApiResponse(responseCode = BAD_REQUEST_CODE, description = MISSING_USER_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF))),
            @ApiResponse(responseCode = UNAUTHORIZED_CODE, description = UNAUTHORIZED_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))),
            @ApiResponse(responseCode = FORBIDDEN_CODE, description = FORBIDDEN_WRITE_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.PROFESSOR_NOT_ASSIGNED_403,
                                            ref = OpenApiExamples.PROFESSOR_NOT_ASSIGNED_403_REF),
                                    @ExampleObject(name = READ_ONLY_EXAMPLE,
                                            ref = OpenApiExamples.PROFESSOR_READ_ONLY_403_REF),
                                    @ExampleObject(name = MARKET_DISABLED_EXAMPLE,
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)})),
            @ApiResponse(responseCode = NOT_FOUND_CODE, description = NOT_FOUND_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.CHEST_NOT_FOUND_404,
                                    ref = OpenApiExamples.CHEST_NOT_FOUND_404_REF))),
            @ApiResponse(responseCode = CONFLICT_CODE, description = STATE_CONFLICT_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.CHEST_STATE_CONFLICT_409,
                                    ref = OpenApiExamples.CHEST_STATE_CONFLICT_409_REF))),
            @ApiResponse(responseCode = UNAVAILABLE_CODE, description = UNAVAILABLE_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF)))
    })
    @RequirePermission(value = MarketPermissions.CHEST_WRITE, legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @PostMapping(value = "/{chestId}/deactivate", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ChestResponseDto> deactivateChest(
            @CallerOrganization UUID organizationId,
            @Parameter(description = COURSE_ID_DESCRIPTION, required = true, example = COURSE_ID_EXAMPLE)
            @PathVariable String courseId,
            @Parameter(description = CHEST_ID_DESCRIPTION, required = true, example = CHEST_ID_EXAMPLE)
            @PathVariable Long chestId,
            @Parameter(description = USER_ID_DESCRIPTION, required = true, example = USER_ID_EXAMPLE)
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            Authentication authentication) {
        authorize(courseId, userId, authentication, CourseAccessLevel.WRITE);
        return ResponseEntity.ok(manageService.deactivate(organizationId, courseId, chestId));
    }

    /**
     * Discards a draft chest (logical delete).
     *
     * @param organizationId organization of the caller
     * @param courseId course of the chest
     * @param chestId draft to discard
     * @param userId professor from the Gateway
     * @param authentication gateway principal
     * @return 204 without body
     */
    @Operation(summary = "Descartar un borrador de cofre",
            description = "Borrado lógico de un cofre en DRAFT y de sus premios; después responde 404.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Borrador descartado"),
            @ApiResponse(responseCode = BAD_REQUEST_CODE, description = MISSING_USER_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF))),
            @ApiResponse(responseCode = UNAUTHORIZED_CODE, description = UNAUTHORIZED_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))),
            @ApiResponse(responseCode = FORBIDDEN_CODE, description = FORBIDDEN_WRITE_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.PROFESSOR_NOT_ASSIGNED_403,
                                            ref = OpenApiExamples.PROFESSOR_NOT_ASSIGNED_403_REF),
                                    @ExampleObject(name = READ_ONLY_EXAMPLE,
                                            ref = OpenApiExamples.PROFESSOR_READ_ONLY_403_REF),
                                    @ExampleObject(name = MARKET_DISABLED_EXAMPLE,
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)})),
            @ApiResponse(responseCode = NOT_FOUND_CODE, description = NOT_FOUND_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.CHEST_NOT_FOUND_404,
                                    ref = OpenApiExamples.CHEST_NOT_FOUND_404_REF))),
            @ApiResponse(responseCode = CONFLICT_CODE, description = STATE_CONFLICT_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.CHEST_STATE_CONFLICT_409,
                                    ref = OpenApiExamples.CHEST_STATE_CONFLICT_409_REF))),
            @ApiResponse(responseCode = UNAVAILABLE_CODE, description = UNAVAILABLE_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF)))
    })
    @RequirePermission(value = MarketPermissions.CHEST_WRITE, legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @DeleteMapping("/{chestId}")
    public ResponseEntity<Void> discardChest(
            @CallerOrganization UUID organizationId,
            @Parameter(description = COURSE_ID_DESCRIPTION, required = true, example = COURSE_ID_EXAMPLE)
            @PathVariable String courseId,
            @Parameter(description = CHEST_ID_DESCRIPTION, required = true, example = CHEST_ID_EXAMPLE)
            @PathVariable Long chestId,
            @Parameter(description = USER_ID_DESCRIPTION, required = true, example = USER_ID_EXAMPLE)
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            Authentication authentication) {
        authorize(courseId, userId, authentication, CourseAccessLevel.WRITE);
        manageService.discard(organizationId, courseId, chestId);
        return ResponseEntity.noContent().build();
    }

    /**
     * Reads one chest of the course.
     *
     * @param organizationId organization of the caller
     * @param courseId course of the chest
     * @param chestId chest to read
     * @param userId professor from the Gateway
     * @param authentication gateway principal
     * @return the chest with its version
     */
    @Operation(summary = "Ver un cofre del curso",
            description = "Devuelve el cofre en cualquier estado, con premios, probabilidades, avisos y la version "
                    + "que exige la edición. Los avisos son los de la evaluación (OFFER_SOLD_OUT solo aparece al "
                    + "copiar una oferta). Alcanza con permiso de lectura.")
    @ApiResponses({
            @ApiResponse(responseCode = OK_CODE, description = "Cofre del curso",
                    content = @Content(mediaType = JSON, schema = @Schema(implementation = ChestResponseDto.class))),
            @ApiResponse(responseCode = BAD_REQUEST_CODE, description = MISSING_USER_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF))),
            @ApiResponse(responseCode = UNAUTHORIZED_CODE, description = UNAUTHORIZED_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))),
            @ApiResponse(responseCode = FORBIDDEN_CODE, description = FORBIDDEN_READ_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.PROFESSOR_NOT_ASSIGNED_403,
                                            ref = OpenApiExamples.PROFESSOR_NOT_ASSIGNED_403_REF),
                                    @ExampleObject(name = MARKET_DISABLED_EXAMPLE,
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)})),
            @ApiResponse(responseCode = NOT_FOUND_CODE, description = NOT_FOUND_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.CHEST_NOT_FOUND_404,
                                    ref = OpenApiExamples.CHEST_NOT_FOUND_404_REF))),
            @ApiResponse(responseCode = UNAVAILABLE_CODE, description = UNAVAILABLE_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF)))
    })
    @RequirePermission(value = MarketPermissions.CHEST_READ, legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @GetMapping(value = "/{chestId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ChestResponseDto> getChest(
            @CallerOrganization UUID organizationId,
            @Parameter(description = COURSE_ID_DESCRIPTION, required = true, example = COURSE_ID_EXAMPLE)
            @PathVariable String courseId,
            @Parameter(description = CHEST_ID_DESCRIPTION, required = true, example = CHEST_ID_EXAMPLE)
            @PathVariable Long chestId,
            @Parameter(description = USER_ID_DESCRIPTION, required = true, example = USER_ID_EXAMPLE)
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            Authentication authentication) {
        authorize(courseId, userId, authentication, CourseAccessLevel.READ);
        return ResponseEntity.ok(queryService.detail(organizationId, courseId, chestId));
    }

    /**
     * Pages the chests of the course.
     *
     * @param organizationId organization of the caller
     * @param courseId course of the chests
     * @param page zero-based page index
     * @param size page size, clamped to 100
     * @param status only this state when present
     * @param search name search, passed as received; the service folds,
     *               trims and bounds it
     * @param userId professor from the Gateway
     * @param authentication gateway principal
     * @return the page of chests
     */
    @Operation(summary = "Listar los cofres del curso",
            description = "Cofres no descartados del curso, del último editado al primero, en cualquier estado o "
                    + "solo en status. Con search, solo los cofres cuyo nombre lo contiene. Cada uno trae lo mismo "
                    + "que el detalle. Alcanza con permiso de lectura.")
    @ApiResponses({
            @ApiResponse(responseCode = OK_CODE, description = "Página de cofres",
                    content = @Content(mediaType = JSON,
                            schema = @Schema(implementation = ChestPageResponseDto.class))),
            @ApiResponse(responseCode = BAD_REQUEST_CODE, description = "page negativa o demasiado grande, size menor a 1, "
                    + "status desconocido o search de más de 100 caracteres (chest-invalid-parameters), o falta "
                    + "X-User-Id",
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                            ref = OpenApiExamples.BAD_REQUEST_400_REF),
                                    @ExampleObject(name = OpenApiExamples.CHEST_INVALID_PARAMETERS_400,
                                            ref = OpenApiExamples.CHEST_INVALID_PARAMETERS_400_REF)})),
            @ApiResponse(responseCode = UNAUTHORIZED_CODE, description = UNAUTHORIZED_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))),
            @ApiResponse(responseCode = FORBIDDEN_CODE, description = FORBIDDEN_READ_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.PROFESSOR_NOT_ASSIGNED_403,
                                            ref = OpenApiExamples.PROFESSOR_NOT_ASSIGNED_403_REF),
                                    @ExampleObject(name = MARKET_DISABLED_EXAMPLE,
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)})),
            @ApiResponse(responseCode = UNAVAILABLE_CODE, description = UNAVAILABLE_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF)))
    })
    @RequirePermission(value = MarketPermissions.CHEST_READ, legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<PageResponseDto<ChestResponseDto>> listChests(
            @CallerOrganization UUID organizationId,
            @Parameter(description = COURSE_ID_DESCRIPTION, required = true, example = COURSE_ID_EXAMPLE)
            @PathVariable String courseId,
            @Parameter(description = "Página, desde 0", example = "0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Tamaño de página, recortado a 100", example = "20")
            @RequestParam(defaultValue = "20") int size,
            @Parameter(description = "Solo cofres en este estado; sin él, todos",
                    schema = @Schema(allowableValues = {"DRAFT", "PUBLISHED", "DEACTIVATED"}))
            @RequestParam(required = false) String status,
            @Parameter(description = SEARCH_DESCRIPTION, example = "práctica",
                    schema = @Schema(type = "string", maxLength = ChestLimits.MAX_SEARCH_LENGTH))
            @RequestParam(required = false) String search,
            @Parameter(description = USER_ID_DESCRIPTION, required = true, example = USER_ID_EXAMPLE)
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            Authentication authentication) {
        authorize(courseId, userId, authentication, CourseAccessLevel.READ);
        return ResponseEntity.ok(queryService.list(organizationId, courseId, page, size, status, search));
    }

    /**
     * Requires the access to the chests of the course; it runs before any
     * service transaction opens.
     *
     * @param courseId course of the request
     * @param userId user from the Gateway
     * @param authentication gateway principal
     * @param level access the operation needs
     */
    private void authorize(String courseId, String userId, Authentication authentication, CourseAccessLevel level) {
        accessGate.require(courseId, userId, rolesOf(authentication), level);
    }

    /**
     * Reads the roles of the gateway principal.
     *
     * @param authentication gateway principal, {@code null} when absent
     * @return its roles, empty when there is no principal
     */
    private static Set<UserRole> rolesOf(Authentication authentication) {
        return authentication == null ? Set.of() : UserRole.fromAuthorities(authentication.getAuthorities());
    }
}
