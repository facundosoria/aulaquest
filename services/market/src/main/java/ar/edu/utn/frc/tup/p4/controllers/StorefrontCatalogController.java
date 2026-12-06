package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.CallerOrganization;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.configs.MarketServiceScopes;
import ar.edu.utn.frc.tup.p4.configs.OpenApiExamples;
import ar.edu.utn.frc.tup.p4.configs.ServiceCallerGuard;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.storefront.StorefrontOfferDto;
import ar.edu.utn.frc.tup.p4.models.StorefrontCatalogParams;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.CatalogListQuery;
import ar.edu.utn.frc.tup.p4.services.StorefrontCatalogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.UUID;

/**
 * Controller providing student storefront catalog endpoints.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/market}/courses/{courseId}/catalog")
@RequiredArgsConstructor
@Tag(name = "Student Storefront", description = "Endpoints for students to browse catalog")
public class StorefrontCatalogController {

    /**
     * Swagger description of the gateway user id header.
     */
    private static final String USER_ID_DESCRIPTION = "ID del usuario inyectado por el API Gateway";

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
     * Service handling storefront business logic.
     */
    private final StorefrontCatalogService storefrontCatalogService;

    /**
     * Retrieves one page of the published catalog items for the course
     *     cohort.
     *
     * @param courseId  course cohort identifier
     * @param itemType legacy camelCase category filter, only without page or
     *     size
     * @param params    item_type, q, sort, affordable_up_to, page and size
     *     query parameters
     * @param userId    requesting student ID from Gateway
     * @param organizationId organization of the caller, from the gateway
     * @param authentication principal built by the gateway identity filter;
     *     its authorities are the roles (US-5214 T05)
     * @return an array without page/size, otherwise the paginated response
     *     with one page of
     *     available items
     */
    @Operation(
            summary = "Consultar vitrina de ofertas del curso",
            description = "Devuelve una página de las ofertas activas del curso al que pertenece el alumno (US-094). "
                    + "Con page o size devuelve una pagina; sin ambos conserva el array completo."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Página de ofertas recuperada con éxito",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(oneOf = {PageResponseDto.class, StorefrontOfferDto[].class})
                    )
            ),
            @ApiResponse(
                    responseCode = "403",
                    description = "El alumno no está matriculado en el curso o el Mercado del curso no está habilitado "
                            + "(COURSE_MARKET_DISABLED: cohorte DRAFT, ARCHIVED, desactivada o inexistente)",
                    content = @Content(
                            mediaType = "application/problem+json",
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.FORBIDDEN_403, ref = OpenApiExamples.FORBIDDEN_403_REF),
                                    @ExampleObject(name = "Mercado deshabilitado",
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)
                            }
                    )
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = MISSING_USER_ID_DESCRIPTION,
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400, ref = OpenApiExamples.BAD_REQUEST_400_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = "401",
                    description = NOT_AUTHENTICATED_DESCRIPTION,
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401, ref = OpenApiExamples.UNAUTHORIZED_401_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = "503",
                    description = "El servicio de cursos no está disponible (type course-service-unavailable)",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF)
                    )
            )
    })
    @RequirePermission(value = MarketPermissions.STORE_READ, legacyRoles = {"STUDENT", "ADMIN", "GESTOR"},
            serviceScopes = MarketServiceScopes.CATALOG_READ)
    @PreAuthorize(ServiceCallerGuard.PRE_AUTHORIZE)
    @GetMapping
    public ResponseEntity<?> getCourseCatalog(
            @Parameter(description = "Identificador del curso-cohorte", required = true, example = "COURSE_PROG4_2026")
            @PathVariable String courseId,
            @ParameterObject @ModelAttribute StorefrontCatalogParams params,
            @Parameter(hidden = true) @RequestParam(name = "itemType", required = false) ItemType itemType,
            @Parameter(description = USER_ID_DESCRIPTION, required = true)
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId,
            Authentication authentication) {

        boolean paged = params.page() != null || params.size() != null;
        CatalogListQuery query = paged ? params.toQuery() : params.toQuery().legacy(itemType);
        PageResponseDto<StorefrontOfferDto> result = storefrontCatalogService.getCourseCatalog(
                organizationId, courseId, userId, query, UserRole.fromAuthorities(authentication.getAuthorities()));
        return ResponseEntity.ok(paged ? result : result.content());
    }

    /**
     * Retrieves the detail of a specific active catalog offer in the course
     * cohort (US-098).
     *
     * @param courseId  course cohort identifier
     * @param itemId    unique item offer identifier
     * @param userId    requesting student ID from Gateway
     * @param organizationId organization of the caller, from the gateway
     * @param authentication principal built by the gateway identity filter;
     *     its authorities are the roles (US-5214 T05)
     * @return response with offer detail
     */
    @Operation(
            summary = "Consultar detalle de una oferta del curso",
            description = "Devuelve información detallada de la oferta si pertenece al curso del alumno (US-098)."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Detalle de la oferta recuperado con éxito",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = StorefrontOfferDto.class)
                    )
            ),
            @ApiResponse(
                    responseCode = "403",
                    description = "El alumno no está matriculado en el curso o el Mercado del curso no está habilitado "
                            + "(COURSE_MARKET_DISABLED: cohorte DRAFT, ARCHIVED, desactivada o inexistente)",
                    content = @Content(
                            mediaType = "application/problem+json",
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.FORBIDDEN_403, ref = OpenApiExamples.FORBIDDEN_403_REF),
                                    @ExampleObject(name = "Mercado deshabilitado",
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)
                            }
                    )
            ),
            @ApiResponse(
                    responseCode = "404",
                    description = "La oferta no existe en el curso o no está disponible",
                    content = @Content(
                            mediaType = "application/problem+json",
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.NOT_FOUND_404, ref = OpenApiExamples.NOT_FOUND_404_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = "409",
                    description = "La oferta venció (publicationExpiresAt ya pasó)",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.CONFLICT_409, ref = OpenApiExamples.CONFLICT_409_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = MISSING_USER_ID_DESCRIPTION,
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400, ref = OpenApiExamples.BAD_REQUEST_400_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = "401",
                    description = NOT_AUTHENTICATED_DESCRIPTION,
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401, ref = OpenApiExamples.UNAUTHORIZED_401_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = "503",
                    description = "El servicio de cursos no está disponible (type course-service-unavailable)",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF)
                    )
            )
    })
    @RequirePermission(value = MarketPermissions.STORE_READ, legacyRoles = {"STUDENT", "ADMIN", "GESTOR"},
            serviceScopes = MarketServiceScopes.CATALOG_READ)
    @PreAuthorize(ServiceCallerGuard.PRE_AUTHORIZE)
    @GetMapping("/{itemId}")
    public ResponseEntity<StorefrontOfferDto> getCourseOfferDetail(
            @Parameter(description = "Identificador del curso-cohorte", required = true, example = "COURSE_PROG4_2026")
            @PathVariable String courseId,
            @Parameter(description = "Identificador único de la oferta / artículo", required = true, example = "1")
            @PathVariable Long itemId,
            @Parameter(description = USER_ID_DESCRIPTION, required = true)
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId,
            Authentication authentication) {
        StorefrontOfferDto detail = storefrontCatalogService.getOfferDetailForCourse(
                organizationId, courseId, itemId, userId, UserRole.fromAuthorities(authentication.getAuthorities()));
        return ResponseEntity.ok(detail);
    }
}
