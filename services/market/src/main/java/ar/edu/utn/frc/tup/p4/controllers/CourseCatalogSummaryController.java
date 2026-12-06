package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.CallerOrganization;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.configs.MarketServiceScopes;
import ar.edu.utn.frc.tup.p4.configs.OpenApiExamples;
import ar.edu.utn.frc.tup.p4.configs.ServiceCallerGuard;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.manage.CourseCatalogSummaryDto;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.CourseCatalogSummaryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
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
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Controller exposing a batched catalog summary of several course cohorts,
 * used by the cohort cards of the marketplace cohort picker so they do not
 * need one request per card.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/market}/courses/catalog/summary")
@RequiredArgsConstructor
@Tag(name = "Professor Catalog Management", description = "Endpoints for course instructors to manage offers and stock")
public class CourseCatalogSummaryController {

    /**
     * Service building the batched catalog summary.
     */
    private final CourseCatalogSummaryService catalogSummaryService;

    /**
     * Summarizes the catalog of the requested course cohorts.
     *
     * @param courseIds course cohort identifiers, comma separated or
     *     repeated, at most 50
     * @param userId requesting user ID from Gateway
     * @param organizationId organization of the caller, from the gateway
     * @param authentication principal built by the gateway identity filter;
     *     its authorities are the roles, so a service with {@code MS} reads
     *     every course (US-5214 T05)
     * @return one summary per course the user can manage, in request order
     */
    @Operation(
            summary = "Resumen de vitrinas de varias cohortes",
            description = "Devuelve, en una sola respuesta, la cantidad de ofertas activas e inactivas y la última "
                    + "actualización del catálogo de cada cohorte pedida. Un docente solo recibe las cohortes que dicta; "
                    + "ADMIN, GESTOR y un servicio con MS reciben todas. Las cohortes sin ofertas vuelven con "
                    + "contadores en 0."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Resumen recuperado con éxito (los cursos con mercado deshabilitado se omiten de la respuesta)",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            array = @ArraySchema(schema = @Schema(implementation = CourseCatalogSummaryDto.class))
                    )
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = "Falta courseIds, viene vacío o supera las 50 cohortes, o falta la cabecera X-User-Id",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400, ref = OpenApiExamples.BAD_REQUEST_400_REF))
            ),
            @ApiResponse(
                    responseCode = "403",
                    description = "El usuario no tiene rol de gestión de vitrinas",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.FORBIDDEN_403, ref = OpenApiExamples.FORBIDDEN_403_REF))
            ),
            @ApiResponse(
                    responseCode = "401",
                    description = "La petición no trae identidad validada por el Gateway",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401, ref = OpenApiExamples.UNAUTHORIZED_401_REF))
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
    @RequirePermission(value = MarketPermissions.CATALOG_MANAGEMENT_READ, legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"},
            serviceScopes = MarketServiceScopes.CATALOG_READ)
    @PreAuthorize(ServiceCallerGuard.PRE_AUTHORIZE)
    @GetMapping
    public ResponseEntity<List<CourseCatalogSummaryDto>> getCatalogSummaries(
            @Parameter(description = "Identificadores de cohorte (máx. 50)", required = true,
                    example = "COURSE_PROG4_2026,COURSE_PROG3_2026")
            @RequestParam List<String> courseIds,
            @Parameter(description = "ID del usuario desde el Gateway", required = true, example = "201")
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId,
            Authentication authentication
    ) {
        return ResponseEntity.ok(catalogSummaryService.getCatalogSummaries(organizationId, courseIds, userId,
                UserRole.fromAuthorities(authentication.getAuthorities())));
    }
}
