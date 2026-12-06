package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.CallerOrganization;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.configs.OpenApiExamples;
import ar.edu.utn.frc.tup.p4.configs.ServiceCallerGuard;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributorsDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributorsSummaryDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalProfessorViewDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalStudentViewDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalSummaryDto;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.models.GoalListQuery;
import ar.edu.utn.frc.tup.p4.models.GoalPageQuery;
import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.services.GoalQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Read endpoints of the collective goals of a course for its enrolled students
 * and its professors (US-9478).
 *
 * <p>Professors and administrators see the professor view; students see the
 * student view with their own contribution. In every case the market of the
 * course must be enabled, and students must be enrolled while professors must
 * be assigned to the course (administrators skip the assignment check).</p>
 */
@RestController
@RequestMapping("${app.api.private-path:/api/market}/courses/{courseId}/goals")
@RequiredArgsConstructor
@Tag(name = "Course Goals",
        description = "Consulta de metas colectivas del curso para alumnos y docentes (US-9478)")
public class CourseGoalQueryController {

    /** Logger instance for this controller. */
    private static final Logger LOGGER = LoggerFactory.getLogger(CourseGoalQueryController.class);

    /**
     * Roles that receive the professor view; a GESTOR is checked against its GESTOR
     * membership.
     */
    private static final Set<UserRole> PROFESSOR_VIEW_ROLES =
            EnumSet.of(UserRole.PROFESSOR, UserRole.GESTOR, UserRole.ADMIN);

    /** Roles that skip the course assignment check. */
    private static final Set<UserRole> ASSIGNMENT_BYPASS_ROLES = EnumSet.of(UserRole.ADMIN);

    /** Largest page size a caller can ask for. */
    private static final int MAX_PAGE_SIZE = 100;

    /** Property goals are sorted by, newest first. */
    private static final String SORT_PROPERTY = "createdAt";

    /** JSON media type, reused across response documentation. */
    private static final String APPLICATION_JSON_MEDIA_TYPE = "application/json";

    /** RFC 9457 problem+json media type, reused across error response docs. */
    private static final String PROBLEM_JSON_MEDIA_TYPE = "application/problem+json";

    /** HTTP 200 OK response code. */
    private static final String OK_RESPONSE_CODE = "200";

    /** HTTP 400 Bad Request code for error responses. */
    private static final String BAD_REQUEST_RESPONSE_CODE = "400";

    /** HTTP 401 Unauthorized code for error responses. */
    private static final String UNAUTHORIZED_RESPONSE_CODE = "401";

    /** HTTP 403 Forbidden response code. */
    private static final String FORBIDDEN_RESPONSE_CODE = "403";

    /** HTTP 404 Not Found response code. */
    private static final String NOT_FOUND_RESPONSE_CODE = "404";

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

    /** Description for the user id header parameter. */
    private static final String USER_ID_DESCRIPTION = "ID del alumno o docente que opera desde el Gateway";

    /** Name of the market disabled OpenAPI example. */
    private static final String MARKET_DISABLED_EXAMPLE_NAME = "Mercado deshabilitado";

    /** Name of the student not enrolled OpenAPI example. */
    private static final String STUDENT_NOT_ENROLLED_EXAMPLE_NAME = "Alumno no inscripto";

    /** Swagger description of the 403 response. */
    private static final String FORBIDDEN_DESCRIPTION =
            "El usuario no está inscripto en el curso, no es docente asignado o el mercado no está habilitado "
                    + "(COURSE_MARKET_DISABLED)";

    /** Swagger description of the 401 response without gateway identity. */
    private static final String NOT_AUTHENTICATED_DESCRIPTION =
            "La petición no trae identidad validada por el Gateway";

    /** Swagger description of the 503 response when Cursos is unavailable. */
    private static final String COURSE_SERVICE_UNAVAILABLE_DESCRIPTION =
            "El servicio de cursos no está disponible (type course-service-unavailable)";

    /** Legacy student role allowed to read the goals. */
    private static final String LEGACY_STUDENT = "STUDENT";

    /** Legacy professor role allowed to read the goals and their contributors. */
    private static final String LEGACY_PROFESSOR = "PROFESSOR";

    /** Legacy administrator role allowed to read the goals and their contributors. */
    private static final String LEGACY_ADMIN = "ADMIN";

    /** Message when a role cannot read goals. */
    private static final String ROLE_NOT_ALLOWED_MESSAGE =
            "El rol del usuario no permite consultar las metas del curso: ";

    /** Message when a professor or administrator has no usable user id. */
    private static final String PROFESSOR_NOT_ASSIGNED_MESSAGE =
            "Usuario no posee permisos de docente asignado al curso: ";

    /** Read side of the collective goals. */
    private final GoalQueryService goalQueryService;

    /** Guard verifying if the course market is enabled (cohort ACTIVE). */
    private final CourseMarketAvailabilityService courseMarketAvailabilityService;

    /** Service checking course membership and professor access level. */
    private final CourseMembershipService courseMembershipService;

    /**
     * Lists the collective goals of a course. Students see every status but
     * DRAFT; professors and administrators see every non deleted goal.
     *
     * @param courseId course cohort identifier
     * @param status optional status filter
     * @param filter optional filters and ordering, applied before pagination
     * @param pagination requested page and size
     * @param userId requesting user ID from Gateway
     * @param organizationId organization of the caller, from the gateway
     * @param authentication principal built by the gateway identity filter
     * @return page of goal summaries, newest first
     */
    @Operation(
            summary = "Listar las metas colectivas del curso",
            description = "Devuelve una página de metas del curso, de la más nueva a la más vieja. El alumno inscripto "
                    + "ve las metas OPEN, SETTLING, FUNDED, FORFEITING, FAILED y CANCELLED, nunca los borradores; el "
                    + "docente asignado ve todas salvo las borradas. El progreso se calcula sobre el monto "
                    + "confirmado (US-9478). Los filtros statuses, benefit_type, contribution_mode y q se aplican antes de paginar; "
                    + "sort admite CLOSES_AT, PROGRESS y NAME, con desempate estable por id."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = OK_RESPONSE_CODE,
                    description = "Página de metas del curso"
            ),
            @ApiResponse(
                    responseCode = BAD_REQUEST_RESPONSE_CODE,
                    description = "Estado inexistente en el filtro o falta la cabecera requerida",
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
                                    @ExampleObject(name = STUDENT_NOT_ENROLLED_EXAMPLE_NAME,
                                            ref = OpenApiExamples.STUDENT_NOT_ENROLLED_403_REF),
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
    @RequirePermission(value = MarketPermissions.GOAL_READ, legacyRoles = {LEGACY_STUDENT, LEGACY_PROFESSOR, LEGACY_ADMIN})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<PageResponseDto<GoalSummaryDto>> listGoals(
            @Parameter(description = COURSE_ID_DESCRIPTION, required = true, example = COURSE_ID_EXAMPLE)
            @PathVariable String courseId,
            @Parameter(description = "Filtro opcional por estado de la meta", example = "OPEN")
            @RequestParam(required = false) GoalStatus status,
            @ParameterObject @ModelAttribute GoalListQuery filter,
            @ParameterObject @ModelAttribute GoalPageQuery pagination,
            @Parameter(description = USER_ID_DESCRIPTION, required = true)
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId,
            Authentication authentication
    ) {
        int page = Math.max(pagination.page(), 0);
        int size = Math.min(Math.max(pagination.size(), 1), MAX_PAGE_SIZE);
        boolean professorView = requireAccess(courseId, userId, authentication);
        // The professor's default order (finished goals last, newest
        // first) lives in the specification, so every professor page
        // goes through it.
        if (filter.statuses() != null || filter.benefitType() != null || filter.contributionModes() != null
                || filter.search() != null || filter.order() != null || professorView) {
            List<GoalStatus> selected = filter.statuses() == null ? List.of(GoalStatus.values()) : filter.statuses();
            if (status != null) {
                selected = selected.stream().filter(status::equals).toList();
            }
            GoalListQuery selectedFilter = new GoalListQuery(selected, filter.benefitType(),
                    filter.contributionModes(), filter.search(), filter.order());
            Page<GoalSummaryDto> filtered = goalQueryService.listFiltered(organizationId, courseId, selectedFilter,
                    !professorView, PageRequest.of(page, size));
            return ResponseEntity.ok(PageResponseDto.from(filtered));
        }
        Pageable pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE),
                Sort.by(Sort.Direction.DESC, SORT_PROPERTY));
        Page<GoalSummaryDto> goals = goalQueryService.listForStudent(organizationId, courseId, status, pageable);
        return ResponseEntity.ok(PageResponseDto.from(goals));
    }

    /**
     * Returns the detail of one goal: the student view with the caller's own
     * contribution, or the professor view.
     *
     * @param courseId course cohort identifier
     * @param goalId goal identifier
     * @param userId requesting user ID from Gateway
     * @param organizationId organization of the caller, from the gateway
     * @param authentication principal built by the gateway identity filter
     * @return {@link GoalStudentViewDto} for students,
     *         {@link GoalProfessorViewDto} otherwise
     */
    @Operation(
            summary = "Ver el detalle de una meta colectiva",
            description = "Devuelve el detalle de la meta. El alumno inscripto recibe sus totales y su propio aporte "
                    + "(my_contribution), nunca los datos de otros alumnos; el docente asignado recibe además el "
                    + "monto comprometido y si la meta tiene aportes. Una meta no visible para el alumno responde "
                    + "404 (US-9478)."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = OK_RESPONSE_CODE,
                    description = "Detalle de la meta; la forma depende del rol del llamador",
                    content = @Content(
                            mediaType = APPLICATION_JSON_MEDIA_TYPE,
                            schema = @Schema(oneOf = {GoalStudentViewDto.class, GoalProfessorViewDto.class})
                    )
            ),
            @ApiResponse(
                    responseCode = BAD_REQUEST_RESPONSE_CODE,
                    description = "Falta la cabecera requerida o el identificador no es válido",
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
                                    @ExampleObject(name = STUDENT_NOT_ENROLLED_EXAMPLE_NAME,
                                            ref = OpenApiExamples.STUDENT_NOT_ENROLLED_403_REF),
                                    @ExampleObject(name = MARKET_DISABLED_EXAMPLE_NAME,
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)
                            }
                    )
            ),
            @ApiResponse(
                    responseCode = NOT_FOUND_RESPONSE_CODE,
                    description = "La meta no existe en el curso, fue borrada o no es visible para el alumno",
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.NOT_FOUND_404,
                                    ref = OpenApiExamples.NOT_FOUND_404_REF)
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
    @RequirePermission(value = MarketPermissions.GOAL_READ, legacyRoles = {LEGACY_STUDENT, LEGACY_PROFESSOR, LEGACY_ADMIN})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @GetMapping(value = "/{goalId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Object> getGoal(
            @Parameter(description = COURSE_ID_DESCRIPTION, required = true, example = COURSE_ID_EXAMPLE)
            @PathVariable String courseId,
            @Parameter(description = GOAL_ID_DESCRIPTION, required = true, example = GOAL_ID_EXAMPLE)
            @PathVariable Long goalId,
            @Parameter(description = USER_ID_DESCRIPTION, required = true)
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId,
            Authentication authentication
    ) {
        boolean professorView = requireAccess(courseId, userId, authentication);
        if (professorView) {
            return ResponseEntity.ok(goalQueryService.getForProfessor(organizationId, courseId, goalId));
        }
        return ResponseEntity.ok(goalQueryService.getForStudent(organizationId, courseId, goalId, userId));
    }

    /**
     * Lists who contributed to a goal and who did not. Only for the professors
     * of the course (administrators skip the assignment check); students are
     * refused with 403.
     *
     * @param courseId course cohort identifier
     * @param goalId goal identifier
     * @param userId requesting user ID from Gateway
     * @param organizationId organization of the caller, from the gateway
     * @param authentication principal built by the gateway identity filter
     * @return the contributors with confirmed coins and the students without one
     */
    @Operation(
            summary = "Ver los aportantes y no aportantes de una meta colectiva",
            description = "Solo para el docente del curso. Lista los alumnos con aporte confirmado (HELD, "
                    + "INCREASE_REQUESTED o CHARGED con monedas confirmadas), del más antiguo al más nuevo; "
                    + "confirmed_amount solo se informa en metas FREE y se omite en metas FIXED. Los no "
                    + "aportantes salen del listado de alumnos de Cursos; si Cursos no responde, "
                    + "non_contributors_available es false y la lista queda vacía, sin error (US-9478)."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = OK_RESPONSE_CODE,
                    description = "Aportantes y no aportantes de la meta",
                    content = @Content(
                            mediaType = APPLICATION_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = GoalContributorsDto.class)
                    )
            ),
            @ApiResponse(
                    responseCode = BAD_REQUEST_RESPONSE_CODE,
                    description = "Falta la cabecera requerida o el identificador no es válido",
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = FORBIDDEN_RESPONSE_CODE,
                    description = "El usuario es alumno, no es docente asignado al curso o el mercado no está "
                            + "habilitado (COURSE_MARKET_DISABLED)",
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
                    description = "La meta no existe en el curso o fue borrada",
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.NOT_FOUND_404,
                                    ref = OpenApiExamples.NOT_FOUND_404_REF)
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
    @RequirePermission(value = MarketPermissions.GOAL_CONTRIBUTORS_READ, legacyRoles = {LEGACY_PROFESSOR, LEGACY_ADMIN})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @GetMapping(value = "/{goalId}/contributors", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<GoalContributorsDto> getContributors(
            @Parameter(description = COURSE_ID_DESCRIPTION, required = true, example = COURSE_ID_EXAMPLE)
            @PathVariable String courseId,
            @Parameter(description = GOAL_ID_DESCRIPTION, required = true, example = GOAL_ID_EXAMPLE)
            @PathVariable Long goalId,
            @Parameter(description = USER_ID_DESCRIPTION, required = true)
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId,
            Authentication authentication
    ) {
        requireProfessorAccess(courseId, userId, authentication);
        return ResponseEntity.ok(goalQueryService.getContributors(organizationId, courseId, goalId));
    }

    /**
     * Lists who contributed to a goal and how much, for the students of the
     * course (DEC-048). Professors and administrators may read it too.
     *
     * @param courseId course cohort identifier
     * @param goalId goal identifier
     * @param userId requesting user ID from Gateway
     * @param organizationId organization of the caller, from the gateway
     * @param authentication principal built by the gateway identity filter
     * @return the contributors with confirmed coins, oldest first
     */
    @Operation(
            summary = "Ver quién aportó a una meta colectiva y cuánto",
            description = "Para los alumnos inscriptos y los docentes del curso. Lista los aportes confirmados "
                    + "(HELD, INCREASE_REQUESTED o CHARGED con monedas confirmadas), del más antiguo al más nuevo, "
                    + "con el nombre del alumno, el monto confirmado (también en metas FIXED) y si el aporte es de "
                    + "quien consulta. No informa identificadores de alumnos. Si Cursos no responde, display_name "
                    + "es null. Un borrador no existe para los alumnos (DEC-048)."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = OK_RESPONSE_CODE,
                    description = "Aportantes de la meta",
                    content = @Content(
                            mediaType = APPLICATION_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = GoalContributorsSummaryDto.class)
                    )
            ),
            @ApiResponse(
                    responseCode = BAD_REQUEST_RESPONSE_CODE,
                    description = "Falta la cabecera requerida o el identificador no es válido",
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = FORBIDDEN_RESPONSE_CODE,
                    description = "El usuario no está inscripto ni asignado al curso o el mercado no está "
                            + "habilitado (COURSE_MARKET_DISABLED)",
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
                    description = "La meta no existe en el curso, fue borrada o es un borrador y consulta un alumno",
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.NOT_FOUND_404,
                                    ref = OpenApiExamples.NOT_FOUND_404_REF)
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
    @RequirePermission(value = MarketPermissions.GOAL_READ, legacyRoles = {LEGACY_STUDENT, LEGACY_PROFESSOR, LEGACY_ADMIN})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @GetMapping(value = "/{goalId}/contributors/summary", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<GoalContributorsSummaryDto> getContributorsSummary(
            @Parameter(description = COURSE_ID_DESCRIPTION, required = true, example = COURSE_ID_EXAMPLE)
            @PathVariable String courseId,
            @Parameter(description = GOAL_ID_DESCRIPTION, required = true, example = GOAL_ID_EXAMPLE)
            @PathVariable Long goalId,
            @Parameter(description = USER_ID_DESCRIPTION, required = true)
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId,
            Authentication authentication
    ) {
        boolean studentView = !requireAccess(courseId, userId, authentication);
        return ResponseEntity.ok(goalQueryService.getContributorsSummary(
                organizationId, courseId, goalId, userId, studentView));
    }

    /**
     * Verifies that the caller is a professor of the course: the role must be
     * professor or administrator, the user id must be present, the market of the
     * course must be enabled and the professor must be assigned to the course
     * (administrators skip the assignment check). The role check repeats the
     * security filter, so a student never gets past it.
     *
     * @param courseId course cohort identifier
     * @param userId user identifier from the gateway
     * @param authentication security principal
     */
    private void requireProfessorAccess(String courseId, String userId, Authentication authentication) {
        Set<UserRole> roles = authentication == null
                ? Collections.emptySet()
                : UserRole.fromAuthorities(authentication.getAuthorities());
        if (!UserRole.hasAny(roles, PROFESSOR_VIEW_ROLES)) {
            LOGGER.warn("Access denied: roles {} cannot read the contributors of course {}", roles, courseId);
            throw new ProfessorNotAssignedToCourseException(ROLE_NOT_ALLOWED_MESSAGE + courseId);
        }
        requireUserId(courseId, userId, true);
        courseMarketAvailabilityService.requireEnabled(courseId, userId);
        if (!UserRole.hasAny(roles, ASSIGNMENT_BYPASS_ROLES)) {
            courseMembershipService.requireCourseStaff(courseId, userId, CourseAccessLevel.READ, roles);
        }
    }

    /**
     * Verifies who is asking and answers which view they get: the user id must be
     * present, the market of the course must be enabled and the caller must be an
     * enrolled student or an assigned professor (administrators skip the
     * assignment check).
     *
     * @param courseId course cohort identifier
     * @param userId user identifier from the gateway
     * @param authentication security principal
     * @return {@code true} for the professor view, {@code false} for the student view
     */
    private boolean requireAccess(String courseId, String userId, Authentication authentication) {
        Set<UserRole> roles = authentication == null
                ? Collections.emptySet()
                : UserRole.fromAuthorities(authentication.getAuthorities());
        boolean professorView = UserRole.hasAny(roles, PROFESSOR_VIEW_ROLES);
        if (!professorView && !roles.contains(UserRole.STUDENT)) {
            LOGGER.warn("Access denied: roles {} cannot read the goals of course {}", roles, courseId);
            throw new ProfessorNotAssignedToCourseException(ROLE_NOT_ALLOWED_MESSAGE + courseId);
        }
        requireUserId(courseId, userId, professorView);
        courseMarketAvailabilityService.requireEnabled(courseId, userId);
        if (!professorView) {
            courseMembershipService.requireStudent(courseId, userId);
        } else if (!UserRole.hasAny(roles, ASSIGNMENT_BYPASS_ROLES)) {
            courseMembershipService.requireCourseStaff(courseId, userId, CourseAccessLevel.READ, roles);
        }
        return professorView;
    }

    /**
     * Ensures that the user identifier is not blank.
     *
     * @param courseId course cohort identifier
     * @param userId user identifier
     * @param professorView whether the caller gets the professor view
     */
    private void requireUserId(String courseId, String userId, boolean professorView) {
        if (userId != null && !userId.isBlank()) {
            return;
        }
        LOGGER.warn("Access denied: no user id to read the goals of course {}", courseId);
        if (professorView) {
            throw new ProfessorNotAssignedToCourseException(PROFESSOR_NOT_ASSIGNED_MESSAGE + courseId);
        }
        throw new StudentNotEnrolledException(userId, courseId);
    }
}
