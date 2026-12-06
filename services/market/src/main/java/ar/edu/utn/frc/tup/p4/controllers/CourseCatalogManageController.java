package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.CallerOrganization;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.configs.OpenApiExamples;
import ar.edu.utn.frc.tup.p4.configs.ServiceCallerGuard;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferPublishDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferUpdateDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CourseCatalogManageDto;
import ar.edu.utn.frc.tup.p4.models.ManageCatalogParams;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.CatalogListQuery;
import ar.edu.utn.frc.tup.p4.services.CourseCatalogManageService;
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
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.UUID;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Controller providing course catalog management endpoints
 * for instructors (US-946).
 */
@RestController
@RequestMapping("${app.api.private-path:/api/market}/courses/{courseId}/catalog/manage")
@RequiredArgsConstructor
@Tag(name = "Professor Catalog Management", description = "Endpoints for course instructors to manage offers and stock")
@SuppressWarnings("PMD.AvoidDuplicateLiterals") // legacyRoles repeats the role names of the plan table
public class CourseCatalogManageController {

    /**
     * JSON media type, reused across response documentation.
     */
    private static final String APPLICATION_JSON_MEDIA_TYPE = "application/json";

    /**
     * RFC 9457 problem+json media type, reused across error response docs.
     */
    private static final String PROBLEM_JSON_MEDIA_TYPE = "application/problem+json";

    /**
     * HTTP 403 Forbidden response code, reused across error response docs.
     */
    private static final String FORBIDDEN_RESPONSE_CODE = "403";

    /**
     * Description for the courseId path variable, reused across endpoint
     *     docs.
     */
    private static final String COURSE_ID_DESCRIPTION = "Identificador del curso-cohorte";

    /**
     * Example value for the courseId path variable, reused across endpoint
     *     docs.
     */
    private static final String COURSE_ID_EXAMPLE = "COURSE_PROG4_2026";

    /**
     * HTTP 400 Bad Request response code, reused across error response docs.
     */
    private static final String BAD_REQUEST_RESPONSE_CODE = "400";

    /**
     * HTTP 401 Unauthorized response code, reused across error response docs.
     */
    private static final String UNAUTHORIZED_RESPONSE_CODE = "401";

    /**
     * HTTP 404 Not Found response code, reused by the endpoints on one offer.
     */
    private static final String NOT_FOUND_RESPONSE_CODE = "404";

    /**
     * Swagger description of the 404 response for an offer of another course.
     */
    private static final String OFFER_NOT_FOUND_DESCRIPTION = "La oferta no existe o no pertenece al curso";

    /**
     * HTTP 503 Service Unavailable response code, reused across error docs.
     */
    private static final String SERVICE_UNAVAILABLE_RESPONSE_CODE = "503";

    /**
     * Name of the market disabled OpenAPI example, reused across endpoints.
     */
    private static final String MARKET_DISABLED_EXAMPLE_NAME = "Mercado deshabilitado";

    /**
     * Swagger description of the 503 response when the course service
     * is unavailable.
     */
    private static final String COURSE_SERVICE_UNAVAILABLE_DESCRIPTION =
            "El servicio de cursos no está disponible (type course-service-unavailable)";

    /**
     * Suffix explaining market disabled condition, reused across endpoints.
     */
    private static final String MARKET_DISABLED_SUFFIX =
            "(COURSE_MARKET_DISABLED: cohorte DRAFT, ARCHIVED, desactivada o inexistente)";

    /**
     * Swagger description of the 400 response for a missing {@code
     *     X-User-Id}.
     */
    private static final String MISSING_USER_ID_DESCRIPTION = "Falta la cabecera X-User-Id inyectada por el Gateway";

    /**
     * Swagger description of the 401 response for a request without gateway
     *     identity.
     */
    private static final String NOT_AUTHENTICATED_DESCRIPTION = "La petición no trae identidad validada por el Gateway";

    /**
     * Service handling catalog management business logic.
     */
    private final CourseCatalogManageService catalogManageService;

    /**
     * Retrieves one page of the course catalog offers (active, paused and
     * expired) with stock details for instructor.
     *
     * @param courseId course cohort identifier
     * @param itemType legacy camelCase category filter, only without page or
     *     size
     * @param params item_type, status, q, sort, page and size query
     *     parameters
     * @param userId requesting instructor user ID from Gateway
     * @param organizationId organization of the caller, from the gateway
     * @param authentication principal built by the gateway identity filter;
     *     its authorities are the roles (US-5214 T05)
     * @return an array without page/size, otherwise the paginated response
     *     entity with one page
     *     of course offers
     */
    @Operation(
            summary = "Consultar gestión del catálogo completo del curso",
            description = "Devuelve una página de las ofertas activas, pausadas y vencidas con stock y estado para el "
                    + "profesor (US-946). Con page o size devuelve una pagina; "
                    + "sin ambos conserva el array completo. Filtra y ordena en el servidor. "
                    + "Las ofertas se agrupan siempre por estado: activas, pausadas y vencidas."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Página de ofertas recuperada con éxito para gestión",
                    content = @Content(
                            mediaType = APPLICATION_JSON_MEDIA_TYPE,
                            schema = @Schema(oneOf = {PageResponseDto.class, CourseCatalogManageDto[].class})
                    )
            ),
            @ApiResponse(
                    responseCode = FORBIDDEN_RESPONSE_CODE,
                    description = "El usuario no es docente asignado al curso o el Mercado del curso no está habilitado "
                            + MARKET_DISABLED_SUFFIX,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.FORBIDDEN_403, ref = OpenApiExamples.FORBIDDEN_403_REF),
                                    @ExampleObject(name = MARKET_DISABLED_EXAMPLE_NAME,
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)
                            }
                    )
            ),
            @ApiResponse(
                    responseCode = BAD_REQUEST_RESPONSE_CODE,
                    description = MISSING_USER_ID_DESCRIPTION,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400, ref = OpenApiExamples.BAD_REQUEST_400_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = UNAUTHORIZED_RESPONSE_CODE,
                    description = NOT_AUTHENTICATED_DESCRIPTION,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401, ref = OpenApiExamples.UNAUTHORIZED_401_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = "409",
                    description = "Capacidad no encontrada o conflicto con la oferta",
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.CONFLICT_409, ref = OpenApiExamples.CONFLICT_409_REF)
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
    @RequirePermission(value = MarketPermissions.CATALOG_MANAGEMENT_READ, legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @GetMapping
    public ResponseEntity<?> getCourseCatalogForManagement(
            @Parameter(description = COURSE_ID_DESCRIPTION, required = true, example = COURSE_ID_EXAMPLE)
            @PathVariable String courseId,
            @ParameterObject @ModelAttribute ManageCatalogParams params,
            @Parameter(hidden = true) @RequestParam(name = "itemType", required = false) ItemType itemType,
            @Parameter(description = "ID del docente que consulta desde el Gateway", required = true, example = "201")
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId,
            Authentication authentication
    ) {
        boolean paged = params.page() != null || params.size() != null;
        CatalogListQuery query = paged ? params.toQuery() : params.toQuery().legacy(itemType);
        PageResponseDto<CourseCatalogManageDto> result = catalogManageService.getCourseCatalogForManagement(
                organizationId, courseId, query, userId, UserRole.fromAuthorities(authentication.getAuthorities()));
        return ResponseEntity.ok(paged ? result : result.content());
    }

    /**
     * Retrieves one offer of the course for management, as its row in the
     * listing (tpi-market#353).
     *
     * @param courseId course cohort identifier
     * @param offerId identifier of the offer to read
     * @param userId requesting instructor user ID from Gateway
     * @param organizationId organization of the caller, from the gateway
     * @param authentication principal built by the gateway identity filter;
     *     its authorities are the roles (US-5214 T05)
     * @return response entity with the offer's management representation
     */
    @Operation(
            summary = "Consultar una oferta del catálogo para gestión",
            description = "Devuelve la oferta con stock, unidades vendidas y estado de publicación, igual que su fila "
                    + "en el listado de gestión. Incluye ofertas pausadas, vencidas y legacy (estas siguen siendo de "
                    + "solo lectura: editarlas responde 409)."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Oferta recuperada con éxito para gestión",
                    content = @Content(
                            mediaType = APPLICATION_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = CourseCatalogManageDto.class))
            ),
            @ApiResponse(
                    responseCode = BAD_REQUEST_RESPONSE_CODE,
                    description = MISSING_USER_ID_DESCRIPTION,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400, ref = OpenApiExamples.BAD_REQUEST_400_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = UNAUTHORIZED_RESPONSE_CODE,
                    description = NOT_AUTHENTICATED_DESCRIPTION,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401, ref = OpenApiExamples.UNAUTHORIZED_401_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = FORBIDDEN_RESPONSE_CODE,
                    description = "El usuario no es docente asignado al curso o el Mercado del curso no está habilitado "
                            + MARKET_DISABLED_SUFFIX,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.FORBIDDEN_403, ref = OpenApiExamples.FORBIDDEN_403_REF),
                                    @ExampleObject(name = MARKET_DISABLED_EXAMPLE_NAME,
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)
                            }
                    )
            ),
            @ApiResponse(
                    responseCode = NOT_FOUND_RESPONSE_CODE,
                    description = OFFER_NOT_FOUND_DESCRIPTION,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.NOT_FOUND_404, ref = OpenApiExamples.NOT_FOUND_404_REF)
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
    @RequirePermission(value = MarketPermissions.CATALOG_MANAGEMENT_READ, legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @GetMapping(value = "/{offerId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<CourseCatalogManageDto> getOfferForManagement(
            @Parameter(description = COURSE_ID_DESCRIPTION, required = true, example = COURSE_ID_EXAMPLE)
            @PathVariable String courseId,
            @Parameter(description = "Identificador de la oferta a consultar", required = true, example = "1")
            @PathVariable Long offerId,
            @Parameter(description = "ID del docente que consulta desde el Gateway", required = true, example = "201")
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId,
            Authentication authentication
    ) {
        return ResponseEntity.ok(catalogManageService.getOfferForManagement(organizationId, courseId, offerId, userId,
                UserRole.fromAuthorities(authentication.getAuthorities())));
    }

    /**
     * Publishes a new catalog offer scoped to {@code courseId}.
     *
     * @param courseId course cohort identifier
     * @param request validated publish request
     * @param userId requesting instructor user ID from Gateway
     * @param organizationId organization of the caller, from the gateway
     * @param authentication principal built by the gateway identity filter;
     *     its authorities are the roles (US-5214 T05)
     * @return response entity with the created offer's management
     *     representation
     */
    @Operation(
            summary = "Publicar una nueva oferta en el catálogo del curso",
            description = "Crea una oferta con configuración completa para el tipo de ítem seleccionado (US-92)."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "201",
                    description = "Oferta publicada con éxito",
                    content = @Content(
                            mediaType = APPLICATION_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = CourseCatalogManageDto.class))
            ),
            @ApiResponse(
                    responseCode = BAD_REQUEST_RESPONSE_CODE,
                    description = "Solicitud inválida, configuración incompleta para el tipo de ítem, "
                            + "o falta la cabecera X-User-Id",
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400, ref = OpenApiExamples.BAD_REQUEST_400_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = FORBIDDEN_RESPONSE_CODE,
                    description = "El usuario no es docente asignado al curso, "
                            + "es docente de solo lectura (type professor-read-only), "
                            + "o el Mercado del curso no está habilitado "
                            + MARKET_DISABLED_SUFFIX,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.FORBIDDEN_403, ref = OpenApiExamples.FORBIDDEN_403_REF),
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
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401, ref = OpenApiExamples.UNAUTHORIZED_401_REF)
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
    @RequirePermission(value = MarketPermissions.OFFER_WRITE, legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @PostMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<CourseCatalogManageDto> publishOffer(
            @Parameter(description = COURSE_ID_DESCRIPTION, required = true, example = COURSE_ID_EXAMPLE)
            @PathVariable String courseId,
            @Valid @RequestBody CatalogOfferPublishDto request,
            @Parameter(description = "ID del docente que publica desde el Gateway", required = true, example = "301")
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId,
            Authentication authentication
    ) {
        CourseCatalogManageDto created = catalogManageService.publishOffer(organizationId, courseId, request, userId,
                UserRole.fromAuthorities(authentication.getAuthorities()));
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    /**
     * Edits the mutable fields of an already-published offer.
     *
     * @param courseId course cohort identifier
     * @param offerId identifier of the offer to edit
     * @param request validated edit request
     * @param userId requesting instructor user ID from Gateway
     * @param organizationId organization of the caller, from the gateway
     * @param authentication principal built by the gateway identity filter;
     *     its authorities are the roles (US-5214 T05)
     * @return response entity with the updated offer's management
     *     representation
     */
    @Operation(
            summary = "Editar una oferta ya publicada",
            description = "Actualiza los campos mutables de una oferta; identidad y configuración permanecen inmutables (US-95)."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Oferta actualizada con éxito",
                    content = @Content(
                            mediaType = APPLICATION_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = CourseCatalogManageDto.class))
            ),
            @ApiResponse(
                    responseCode = BAD_REQUEST_RESPONSE_CODE,
                    description = "Solicitud inválida, el nuevo stock viola el piso de unidades vendidas, "
                            + "o falta la cabecera X-User-Id",
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400, ref = OpenApiExamples.BAD_REQUEST_400_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = FORBIDDEN_RESPONSE_CODE,
                    description = "El usuario no es docente asignado al curso, "
                            + "es docente de solo lectura (type professor-read-only), "
                            + "o el Mercado del curso no está habilitado "
                            + MARKET_DISABLED_SUFFIX,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.FORBIDDEN_403, ref = OpenApiExamples.FORBIDDEN_403_REF),
                                    @ExampleObject(name = MARKET_DISABLED_EXAMPLE_NAME,
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)
                            }
                    )
            ),
            @ApiResponse(
                    responseCode = NOT_FOUND_RESPONSE_CODE,
                    description = OFFER_NOT_FOUND_DESCRIPTION,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.NOT_FOUND_404, ref = OpenApiExamples.NOT_FOUND_404_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = UNAUTHORIZED_RESPONSE_CODE,
                    description = NOT_AUTHENTICATED_DESCRIPTION,
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401, ref = OpenApiExamples.UNAUTHORIZED_401_REF)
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
    @RequirePermission(value = MarketPermissions.OFFER_WRITE, legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @ApiResponse(responseCode = "409", description = "Legacy offer is read-only, or stock counters/mode conflict",
            content = @Content(mediaType = PROBLEM_JSON_MEDIA_TYPE, schema = @Schema(implementation = ErrorApi.class),
                    examples = @ExampleObject(name = OpenApiExamples.CONFLICT_409, ref = OpenApiExamples.CONFLICT_409_REF)))
    @PatchMapping(value = "/{offerId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<CourseCatalogManageDto> updateOffer(
            @Parameter(description = COURSE_ID_DESCRIPTION, required = true, example = COURSE_ID_EXAMPLE)
            @PathVariable String courseId,
            @Parameter(description = "Identificador de la oferta a editar", required = true, example = "1")
            @PathVariable Long offerId,
            @Valid @RequestBody CatalogOfferUpdateDto request,
            @Parameter(description = "ID del docente que edita desde el Gateway", required = true, example = "401")
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId,
            Authentication authentication
    ) {
        CourseCatalogManageDto updated = catalogManageService.updateOffer(organizationId, courseId, offerId, request, userId,
                UserRole.fromAuthorities(authentication.getAuthorities()));
        return ResponseEntity.ok(updated);
    }

}
