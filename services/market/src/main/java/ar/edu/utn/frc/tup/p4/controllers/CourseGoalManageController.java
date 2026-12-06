package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.CallerOrganization;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.configs.OpenApiExamples;
import ar.edu.utn.frc.tup.p4.configs.ServiceCallerGuard;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalCreateRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalUpdateRequestDto;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.services.GoalManageService;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

/**
 * Controller providing course collective goal management endpoints
 * for instructors (US-9465, Taiga #9501).
 *
 * <p>Supports creation of goals in draft or immediately published state,
 * publication of drafts, logical discarding, and partial updates (PATCH)
 * subject to student-protection invariants.</p>
 */
@RestController
@RequestMapping("${app.api.private-path:/api/market}/courses/{courseId}/goals")
@RequiredArgsConstructor
@Tag(name = "Professor Goal Management",
        description = "Endpoints para la gestión de metas colectivas por parte del docente (US-9465)")
@SuppressWarnings("PMD.AvoidDuplicateLiterals") // legacyRoles repeats the role names of the plan table
public class CourseGoalManageController {

    /** Logger instance for this controller. */
    private static final Logger LOGGER = LoggerFactory.getLogger(CourseGoalManageController.class);

    /** JSON media type, reused across response documentation. */
    private static final String APPLICATION_JSON_MEDIA_TYPE = "application/json";

    /** RFC 9457 problem+json media type, reused across error response docs. */
    private static final String PROBLEM_JSON_MEDIA_TYPE = "application/problem+json";

    /** HTTP 201 Created response code, reused across response documentation. */
    private static final String CREATED_RESPONSE_CODE = "201";

    /** HTTP 202 Accepted response code for pending holds extension. */
    private static final String ACCEPTED_RESPONSE_CODE = "202";

    /** HTTP 400 Bad Request code for error responses. */
    private static final String BAD_REQUEST_RESPONSE_CODE = "400";

    /** HTTP 401 Unauthorized code for error responses. */
    private static final String UNAUTHORIZED_RESPONSE_CODE = "401";

    /** HTTP 403 Forbidden response code. */
    private static final String FORBIDDEN_RESPONSE_CODE = "403";

    /** HTTP 404 Not Found response code. */
    private static final String NOT_FOUND_RESPONSE_CODE = "404";

    /** HTTP 409 Conflict response code. */
    private static final String CONFLICT_RESPONSE_CODE = "409";

    /** HTTP 503 Service Unavailable code. */
    private static final String SERVICE_UNAVAILABLE_RESPONSE_CODE = "503";

    /** Description for the courseId path variable. */
    private static final String COURSE_ID_DESCRIPTION = "Identificador del curso-cohorte";

    /** Example value for the courseId path variable. */
    private static final String COURSE_ID_EXAMPLE = "COURSE_PROG4_2026";

    /** Description for the goalId path variable. */
    private static final String GOAL_ID_DESCRIPTION = "Identificador de la meta colectiva";

    /** Example value for the goalId path variable. */
    private static final String GOAL_ID_EXAMPLE = "1";

    /** Swagger description of not found response when goal is not found. */
    private static final String GOAL_NOT_FOUND_DESCRIPTION =
            "La meta colectiva no existe o no pertenece al curso";

    /** Description for the userId header parameter. */
    private static final String PROFESSOR_ID_DESCRIPTION = "ID del docente que opera desde el Gateway";

    /** Example value for the professor user ID header parameter. */
    private static final String PROFESSOR_ID_EXAMPLE = "201";

    /** Name of the market disabled OpenAPI example. */
    private static final String MARKET_DISABLED_EXAMPLE_NAME = "Mercado deshabilitado";

    /** Suffix explaining market disabled condition. */
    private static final String MARKET_DISABLED_SUFFIX =
            "(COURSE_MARKET_DISABLED: cohorte DRAFT, ARCHIVED, desactivada o inexistente)";

    /**
     * Swagger description of forbidden response when caller lacks write
     * access or market is disabled.
     */
    private static final String FORBIDDEN_DESCRIPTION =
            "El usuario no es docente asignado al curso, docente de solo lectura o mercado no habilitado "
                    + MARKET_DISABLED_SUFFIX;

    /** Swagger description of the 503 response when Cursos is unavailable. */
    private static final String COURSE_SERVICE_UNAVAILABLE_DESCRIPTION =
            "El servicio de cursos no está disponible (type course-service-unavailable)";

    /** Swagger description of the 400 response for a missing X-User-Id. */
    private static final String MISSING_USER_ID_DESCRIPTION =
            "Falta la cabecera X-User-Id inyectada por el Gateway";

    /** Swagger description of 401 response without gateway identity. */
    private static final String NOT_AUTHENTICATED_DESCRIPTION =
            "La petición no trae identidad validada por el Gateway";

    /**
     * Set of roles that qualify as instructor; a GESTOR is checked against its GESTOR
     * membership.
     */
    private static final Set<UserRole> INSTRUCTOR_ROLES = EnumSet.of(UserRole.PROFESSOR, UserRole.GESTOR);

    /** Set of roles that bypass the course assignment check. */
    private static final Set<UserRole> ASSIGNMENT_BYPASS_ROLES = EnumSet.of(UserRole.ADMIN);

    /** Error message when user is not assigned to course. */
    private static final String NOT_ASSIGNED_MESSAGE =
            "Usuario no posee permisos de docente asignado al curso: ";

    /** Service handling collective goal management business logic. */
    private final GoalManageService goalManageService;

    /** Guard verifying if course market is enabled (cohort ACTIVE). */
    private final CourseMarketAvailabilityService courseMarketAvailabilityService;

    /** Service checking course membership and professor access level. */
    private final CourseMembershipService courseMembershipService;

    /**
     * Creates a new collective goal for a course cohort (US-9465).
     *
     * @param courseId course cohort identifier
     * @param request creation request payload
     * @param userId requesting professor user ID from Gateway
     * @param organizationId organization of the caller, from the gateway
     * @param authentication principal built by gateway identity filter
     * @return response entity with created goal representation
     */
    @Operation(
            summary = "Crear una nueva meta colectiva para el curso",
            description = "Crea una meta colectiva en borrador (DRAFT) o la publica directamente (OPEN) con la "
                    + "configuración acordada (US-9465)."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = CREATED_RESPONSE_CODE,
                    description = "Meta colectiva creada con éxito",
                    content = @Content(
                            mediaType = APPLICATION_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = GoalResponseDto.class)
                    )
            ),
            @ApiResponse(
                    responseCode = BAD_REQUEST_RESPONSE_CODE,
                    description = "Parámetros inválidos para la meta colectiva o falta cabecera requerida",
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = FORBIDDEN_RESPONSE_CODE,
                    description = FORBIDDEN_DESCRIPTION,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.FORBIDDEN_403,
                                            ref = OpenApiExamples.FORBIDDEN_403_REF),
                                    @ExampleObject(name = MARKET_DISABLED_EXAMPLE_NAME,
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)
                            }
                    )
            ),
            @ApiResponse(
                    responseCode = UNAUTHORIZED_RESPONSE_CODE,
                    description = NOT_AUTHENTICATED_DESCRIPTION,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = SERVICE_UNAVAILABLE_RESPONSE_CODE,
                    description = COURSE_SERVICE_UNAVAILABLE_DESCRIPTION,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF)
                    )
            )
    })
    @RequirePermission(value = MarketPermissions.GOAL_WRITE, legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @PostMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<GoalResponseDto> createGoal(
            @Parameter(description = COURSE_ID_DESCRIPTION, required = true, example = COURSE_ID_EXAMPLE)
            @PathVariable String courseId,
            @Valid @RequestBody GoalCreateRequestDto request,
            @Parameter(description = PROFESSOR_ID_DESCRIPTION, required = true, example = PROFESSOR_ID_EXAMPLE)
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId,
            Authentication authentication
    ) {
        validateProfessorAccess(courseId, userId, authentication);
        GoalResponseDto created = goalManageService.create(organizationId, courseId, userId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    /**
     * Partially updates an existing collective goal (PATCH) (US-9465).
     *
     * @param courseId course cohort identifier
     * @param goalId unique goal identifier
     * @param request partial update request payload
     * @param userId requesting professor user ID from Gateway
     * @param organizationId organization of the caller, from the gateway
     * @param authentication principal built by gateway identity filter
     * @return response entity with updated goal representation
     */
    @Operation(
            summary = "Actualizar parcialmente una meta colectiva",
            description = "Actualiza los campos permitidos de la meta colectiva respetando invariantes y "
                    + "protección al estudiante (US-9465)."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Meta colectiva actualizada con éxito",
                    content = @Content(
                            mediaType = APPLICATION_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = GoalResponseDto.class)
                    )
            ),
            @ApiResponse(
                    responseCode = ACCEPTED_RESPONSE_CODE,
                    description = "Extensión de fecha de cierre solicitada y pendiente de confirmación de holds",
                    content = @Content(
                            mediaType = APPLICATION_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = GoalResponseDto.class)
                    )
            ),
            @ApiResponse(
                    responseCode = BAD_REQUEST_RESPONSE_CODE,
                    description = "Parámetros inválidos en la actualización o falta cabecera requerida",
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = FORBIDDEN_RESPONSE_CODE,
                    description = FORBIDDEN_DESCRIPTION,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.FORBIDDEN_403,
                                            ref = OpenApiExamples.FORBIDDEN_403_REF),
                                    @ExampleObject(name = MARKET_DISABLED_EXAMPLE_NAME,
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)
                            }
                    )
            ),
            @ApiResponse(
                    responseCode = NOT_FOUND_RESPONSE_CODE,
                    description = GOAL_NOT_FOUND_DESCRIPTION,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.NOT_FOUND_404,
                                    ref = OpenApiExamples.NOT_FOUND_404_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = CONFLICT_RESPONSE_CODE,
                    description = "La actualización entra en conflicto con las restricciones del estado de "
                            + "la meta o protección del alumno",
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.CONFLICT_409,
                                    ref = OpenApiExamples.CONFLICT_409_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = UNAUTHORIZED_RESPONSE_CODE,
                    description = NOT_AUTHENTICATED_DESCRIPTION,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = SERVICE_UNAVAILABLE_RESPONSE_CODE,
                    description = COURSE_SERVICE_UNAVAILABLE_DESCRIPTION,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF)
                    )
            )
    })
    @RequirePermission(value = MarketPermissions.GOAL_WRITE, legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @PatchMapping(value = "/{goalId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<GoalResponseDto> updateGoal(
            @Parameter(description = COURSE_ID_DESCRIPTION, required = true, example = COURSE_ID_EXAMPLE)
            @PathVariable String courseId,
            @Parameter(description = GOAL_ID_DESCRIPTION, required = true, example = GOAL_ID_EXAMPLE)
            @PathVariable Long goalId,
            @Valid @RequestBody GoalUpdateRequestDto request,
            @Parameter(description = PROFESSOR_ID_DESCRIPTION, required = true, example = PROFESSOR_ID_EXAMPLE)
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId,
            Authentication authentication
    ) {
        validateProfessorAccess(courseId, userId, authentication);
        GoalResponseDto updated = goalManageService.update(organizationId, courseId, goalId, request);
        if (updated.pendingClosesAt() != null) {
            return ResponseEntity.status(HttpStatus.ACCEPTED).body(updated);
        }
        return ResponseEntity.ok(updated);
    }

    /**
     * Publishes a draft collective goal to OPEN status (US-9465).
     *
     * @param courseId course cohort identifier
     * @param goalId unique goal identifier
     * @param userId requesting professor user ID from Gateway
     * @param organizationId organization of the caller, from the gateway
     * @param authentication principal built by gateway identity filter
     * @return response entity with published goal representation
     */
    @Operation(
            summary = "Publicar una meta colectiva en borrador",
            description = "Pasa una meta colectiva de DRAFT a OPEN fijando fecha de publicación y "
                    + "revalidando fecha límite (US-9465)."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Meta colectiva publicada con éxito",
                    content = @Content(
                            mediaType = APPLICATION_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = GoalResponseDto.class)
                    )
            ),
            @ApiResponse(
                    responseCode = BAD_REQUEST_RESPONSE_CODE,
                    description = "La fecha límite de la meta no es válida al publicar o falta cabecera requerida",
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = FORBIDDEN_RESPONSE_CODE,
                    description = FORBIDDEN_DESCRIPTION,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.FORBIDDEN_403,
                                            ref = OpenApiExamples.FORBIDDEN_403_REF),
                                    @ExampleObject(name = MARKET_DISABLED_EXAMPLE_NAME,
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)
                            }
                    )
            ),
            @ApiResponse(
                    responseCode = NOT_FOUND_RESPONSE_CODE,
                    description = GOAL_NOT_FOUND_DESCRIPTION,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.NOT_FOUND_404,
                                    ref = OpenApiExamples.NOT_FOUND_404_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = CONFLICT_RESPONSE_CODE,
                    description = "La meta colectiva no se encuentra en estado DRAFT para ser publicada",
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.CONFLICT_409,
                                    ref = OpenApiExamples.CONFLICT_409_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = UNAUTHORIZED_RESPONSE_CODE,
                    description = NOT_AUTHENTICATED_DESCRIPTION,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = SERVICE_UNAVAILABLE_RESPONSE_CODE,
                    description = COURSE_SERVICE_UNAVAILABLE_DESCRIPTION,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF)
                    )
            )
    })
    @RequirePermission(value = MarketPermissions.GOAL_WRITE, legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @PostMapping(value = "/{goalId}/publish", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<GoalResponseDto> publishGoal(
            @Parameter(description = COURSE_ID_DESCRIPTION, required = true, example = COURSE_ID_EXAMPLE)
            @PathVariable String courseId,
            @Parameter(description = GOAL_ID_DESCRIPTION, required = true, example = GOAL_ID_EXAMPLE)
            @PathVariable Long goalId,
            @Parameter(description = PROFESSOR_ID_DESCRIPTION, required = true, example = PROFESSOR_ID_EXAMPLE)
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId,
            Authentication authentication
    ) {
        validateProfessorAccess(courseId, userId, authentication);
        GoalResponseDto published = goalManageService.publish(organizationId, courseId, goalId);
        return ResponseEntity.ok(published);
    }

    /**
     * Cancels an open collective goal (D11, US-9475, Taiga #9544).
     *
     * <p>Only goals in {@code OPEN} status can be cancelled. Releases all
     * active held contributions with {@code COLLECTIVE_CANCELLED} regardless
     * of the failure policy (D11).</p>
     *
     * @param courseId course cohort identifier
     * @param goalId unique goal identifier
     * @param userId requesting professor user ID from Gateway
     * @param organizationId organization of the caller, from the gateway
     * @param authentication principal built by gateway identity filter
     * @return response entity with cancelled goal representation
     */
    @Operation(
            summary = "Cancelar una meta colectiva abierta",
            description = "Cancela una meta colectiva en estado OPEN liberando las retenciones de los aportes realizados "
                    + "sin pérdida económica (D11, US-9475)."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Meta colectiva cancelada con éxito",
                    content = @Content(
                            mediaType = APPLICATION_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = GoalResponseDto.class)
                    )
            ),
            @ApiResponse(
                    responseCode = BAD_REQUEST_RESPONSE_CODE,
                    description = MISSING_USER_ID_DESCRIPTION,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = FORBIDDEN_RESPONSE_CODE,
                    description = FORBIDDEN_DESCRIPTION,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.FORBIDDEN_403,
                                            ref = OpenApiExamples.FORBIDDEN_403_REF),
                                    @ExampleObject(name = MARKET_DISABLED_EXAMPLE_NAME,
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)
                            }
                    )
            ),
            @ApiResponse(
                    responseCode = NOT_FOUND_RESPONSE_CODE,
                    description = GOAL_NOT_FOUND_DESCRIPTION,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.NOT_FOUND_404,
                                    ref = OpenApiExamples.NOT_FOUND_404_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = CONFLICT_RESPONSE_CODE,
                    description = "La meta colectiva no se encuentra en estado OPEN para ser cancelada (goal-not-open)",
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.CONFLICT_409,
                                    ref = OpenApiExamples.CONFLICT_409_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = UNAUTHORIZED_RESPONSE_CODE,
                    description = NOT_AUTHENTICATED_DESCRIPTION,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = SERVICE_UNAVAILABLE_RESPONSE_CODE,
                    description = COURSE_SERVICE_UNAVAILABLE_DESCRIPTION,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF)
                    )
            )
    })
    @RequirePermission(value = MarketPermissions.GOAL_WRITE, legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @PostMapping(value = "/{goalId}/cancel", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<GoalResponseDto> cancelGoal(
            @Parameter(description = COURSE_ID_DESCRIPTION, required = true, example = COURSE_ID_EXAMPLE)
            @PathVariable String courseId,
            @Parameter(description = GOAL_ID_DESCRIPTION, required = true, example = GOAL_ID_EXAMPLE)
            @PathVariable Long goalId,
            @Parameter(description = PROFESSOR_ID_DESCRIPTION, required = true, example = PROFESSOR_ID_EXAMPLE)
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId,
            Authentication authentication
    ) {
        validateProfessorAccess(courseId, userId, authentication);
        GoalResponseDto cancelled = goalManageService.cancel(organizationId, courseId, goalId);
        return ResponseEntity.ok(cancelled);
    }

    /**
     * Logically discards a draft collective goal (US-9465).
     *
     * @param courseId course cohort identifier
     * @param goalId unique goal identifier
     * @param userId requesting professor user ID from Gateway
     * @param organizationId organization of the caller, from the gateway
     * @param authentication principal built by gateway identity filter
     * @return response entity with no content status
     */
    @Operation(
            summary = "Descartar un borrador de meta colectiva",
            description = "Realiza el borrado lógico de una meta colectiva que se encuentre en estado DRAFT (US-9465)."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "204",
                    description = "Borrador de meta colectiva descartado con éxito"
            ),
            @ApiResponse(
                    responseCode = BAD_REQUEST_RESPONSE_CODE,
                    description = MISSING_USER_ID_DESCRIPTION,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = FORBIDDEN_RESPONSE_CODE,
                    description = FORBIDDEN_DESCRIPTION,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.FORBIDDEN_403,
                                            ref = OpenApiExamples.FORBIDDEN_403_REF),
                                    @ExampleObject(name = MARKET_DISABLED_EXAMPLE_NAME,
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)
                            }
                    )
            ),
            @ApiResponse(
                    responseCode = NOT_FOUND_RESPONSE_CODE,
                    description = GOAL_NOT_FOUND_DESCRIPTION,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.NOT_FOUND_404,
                                    ref = OpenApiExamples.NOT_FOUND_404_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = CONFLICT_RESPONSE_CODE,
                    description = "La meta colectiva no se encuentra en estado DRAFT para ser descartada",
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.CONFLICT_409,
                                    ref = OpenApiExamples.CONFLICT_409_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = UNAUTHORIZED_RESPONSE_CODE,
                    description = NOT_AUTHENTICATED_DESCRIPTION,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = SERVICE_UNAVAILABLE_RESPONSE_CODE,
                    description = COURSE_SERVICE_UNAVAILABLE_DESCRIPTION,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF)
                    )
            )
    })
    @RequirePermission(value = MarketPermissions.GOAL_WRITE, legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @DeleteMapping("/{goalId}")
    public ResponseEntity<Void> discardGoal(
            @Parameter(description = COURSE_ID_DESCRIPTION, required = true, example = COURSE_ID_EXAMPLE)
            @PathVariable String courseId,
            @Parameter(description = GOAL_ID_DESCRIPTION, required = true, example = GOAL_ID_EXAMPLE)
            @PathVariable Long goalId,
            @Parameter(description = PROFESSOR_ID_DESCRIPTION, required = true, example = PROFESSOR_ID_EXAMPLE)
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId,
            Authentication authentication
    ) {
        validateProfessorAccess(courseId, userId, authentication);
        goalManageService.discard(organizationId, courseId, goalId);
        return ResponseEntity.noContent().build();
    }

    /**
     * Validates that the requesting principal is authorized for instructor
     * operations on the given course.
     *
     * <p>Verifies user identifier presence, checks if the course market is
     * enabled via {@link CourseMarketAvailabilityService}, and requires the
     * professor to have write access via {@link CourseMembershipService}.
     * Administrators bypass the assignment check but not user id presence
     * or market availability.</p>
     *
     * @param courseId course cohort identifier
     * @param userId user identifier from gateway
     * @param authentication security authentication principal
     */
    private void validateProfessorAccess(String courseId, String userId, Authentication authentication) {
        Set<UserRole> roles = authentication == null
                ? Collections.emptySet()
                : UserRole.fromAuthorities(authentication.getAuthorities());
        requireUserId(courseId, userId, roles);
        courseMarketAvailabilityService.requireEnabled(courseId, userId);
        validateProfessorWriteAccess(courseId, userId, roles);
    }

    /**
     * Ensures that the user identifier is provided.
     *
     * @param courseId course cohort identifier
     * @param userId user identifier
     * @param roles requesting user roles
     */
    private void requireUserId(String courseId, String userId, Set<UserRole> roles) {
        if (userId == null || userId.isBlank()) {
            if (UserRole.hasAny(roles, ASSIGNMENT_BYPASS_ROLES)) {
                LOGGER.warn("Access denied: no user id for an administrative change on course {}", courseId);
            } else {
                LOGGER.warn("Access denied: no user id to check the assignment to course {}", courseId);
            }
            throw new ProfessorNotAssignedToCourseException(NOT_ASSIGNED_MESSAGE + courseId);
        }
    }

    /**
     * Validates that the requesting user has write access to the course.
     *
     * @param courseId course cohort identifier
     * @param userId user identifier
     * @param roles requesting user roles
     */
    private void validateProfessorWriteAccess(String courseId, String userId, Set<UserRole> roles) {
        if (!requiresAssignmentCheck(roles)) {
            return;
        }

        courseMembershipService.requireCourseStaff(courseId, userId, CourseAccessLevel.WRITE, roles);
    }

    /**
     * Checks if the assignment check is required for the given roles.
     *
     * @param roles requesting user roles
     * @return true if assignment check must be performed, false if bypassed
     */
    private boolean requiresAssignmentCheck(Set<UserRole> roles) {
        if (UserRole.hasAny(roles, ASSIGNMENT_BYPASS_ROLES)) {
            return false;
        }

        boolean hasRequiredRole = UserRole.hasAny(roles, INSTRUCTOR_ROLES);
        if (!hasRequiredRole) {
            LOGGER.warn("Access denied: Principal with roles {} lacks instructor permissions", roles);
            throw new ProfessorNotAssignedToCourseException("Usuario no posee rol de docente para gestionar este curso");
        }

        return true;
    }
}
