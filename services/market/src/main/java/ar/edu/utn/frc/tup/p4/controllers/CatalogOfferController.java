package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.CallerOrganization;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.configs.MarketServiceScopes;
import ar.edu.utn.frc.tup.p4.configs.OpenApiExamples;
import ar.edu.utn.frc.tup.p4.configs.ServiceCallerGuard;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.storefront.StorefrontOfferDto;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.UUID;

/**
 * Controller providing the individual offer endpoint for offer detail consultation
 * (US-098).
 */
@RestController
@RequestMapping({
        "${app.api.private-path:/api/market}/offers",
        "/api/v1/market/offers"
})
@RequiredArgsConstructor
@Tag(name = "Catalog Offers", description = "Endpoints for individual offer detail consultation")
public class CatalogOfferController {

    /**
     * Swagger description of the gateway user id header.
     */
    private static final String USER_ID_DESCRIPTION = "ID del usuario inyectado por el API Gateway";

    /**
     * Swagger description of the 400 response for a missing {@code X-User-Id}.
     */
    private static final String MISSING_USER_ID_DESCRIPTION = "Falta la cabecera X-User-Id inyectada por el Gateway";

    /**
     * Swagger description of the 401 response for a request without gateway identity.
     */
    private static final String NOT_AUTHENTICATED_DESCRIPTION = "La petición no trae identidad validada por el Gateway";

    /**
     * Service handling storefront querying.
     */
    private final StorefrontCatalogService storefrontCatalogService;

    /**
     * Retrieves the full detail of an offer in the catalog (US-098).
     *
     * @param id unique offer identifier
     * @param userId requesting student or user ID from Gateway
     * @param organizationId organization of the caller, from the gateway
     * @param authentication principal built by the gateway identity filter;
     *     its authorities are the roles, so a service with {@code MS} is
     *     administrative (US-5214 T05)
     * @return response with offer detail
     */
    @Operation(
            summary = "Consultar detalle de una oferta",
            description = "Devuelve información detallada de la oferta si pertenece al curso del alumno (US-098)."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Detalle de la oferta obtenido con éxito",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = StorefrontOfferDto.class)
                    )
            ),
            @ApiResponse(
                    responseCode = "403",
                    description = "El alumno no pertenece al curso de la oferta o el Mercado del curso no está habilitado "
                            + "(COURSE_MARKET_DISABLED: cohorte DRAFT, ARCHIVED, desactivada o inexistente)",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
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
                    description = "La oferta no existe o no está disponible",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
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
    @RequirePermission(value = MarketPermissions.OFFER_READ, legacyRoles = {"STUDENT", "PROFESSOR", "ADMIN", "GESTOR"},
            serviceScopes = MarketServiceScopes.CATALOG_READ)
    @PreAuthorize(ServiceCallerGuard.PRE_AUTHORIZE)
    @GetMapping("/{id}")
    public ResponseEntity<StorefrontOfferDto> getOfferDetail(
            @Parameter(description = "Identificador único de la oferta", required = true, example = "1")
            @PathVariable Long id,
            @Parameter(description = USER_ID_DESCRIPTION, required = true)
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId,
            Authentication authentication
    ) {
        StorefrontOfferDto detail = storefrontCatalogService.getOfferDetail(organizationId, id, userId,
                UserRole.fromAuthorities(authentication.getAuthorities()));
        return ResponseEntity.ok(detail);
    }
}
