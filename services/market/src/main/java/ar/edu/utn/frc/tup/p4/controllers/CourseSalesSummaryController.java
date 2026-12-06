package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.CallerOrganization;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.configs.OpenApiExamples;
import ar.edu.utn.frc.tup.p4.configs.ServiceCallerGuard;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.sales.CourseSalesSummaryDto;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.CourseSalesSummaryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Controller exposing the sales summary of a course marketplace, so the
 * professor can see which items are used and adjust prices, stock or offers.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/market}/courses/{courseId}/sales/summary")
@RequiredArgsConstructor
@Tag(name = "Course Sales Summary", description = "Sales summary of a course marketplace for its professor")
public class CourseSalesSummaryController {

    /**
     * Service building the sales summary.
     */
    private final CourseSalesSummaryService salesSummaryService;

    /**
     * Summarizes what was sold in the course over an optional period.
     *
     * @param courseId course cohort identifier
     * @param from first day of the period (inclusive), optional
     * @param to last day of the period (inclusive), optional
     * @param userId requesting user ID from Gateway
     * @param organizationId organization of the caller, from the gateway
     * @param authentication principal built by the gateway identity filter;
     *     its authorities are the roles (US-5214 T05)
     * @return the sales summary of the course
     */
    @Operation(
            summary = "Resumen de ventas del mercado de un curso",
            description = "Devuelve, para un curso y un período, las ofertas vendidas con sus unidades y monedas, el "
                    + "total de monedas gastadas, las compras confirmadas y las fallidas agrupadas por motivo. "
                    + "No incluye datos de alumnos. Un período sin compras vuelve en cero. Un docente solo "
                    + "consulta los cursos que dicta; ADMIN y GESTOR consultan cualquiera."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Resumen recuperado con éxito",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = CourseSalesSummaryDto.class)
                    )
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = "Fecha inválida, 'from' posterior a 'to', o falta la cabecera X-User-Id",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400, ref = OpenApiExamples.BAD_REQUEST_400_REF))
            ),
            @ApiResponse(
                    responseCode = "403",
                    description = "El usuario no dicta el curso, no tiene rol de docente, o el Mercado del curso no está habilitado "
                            + "(COURSE_MARKET_DISABLED: cohorte DRAFT, ARCHIVED, desactivada o inexistente)",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.FORBIDDEN_403, ref = OpenApiExamples.FORBIDDEN_403_REF),
                                    @ExampleObject(name = "Mercado deshabilitado",
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)
                            })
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
    @RequirePermission(value = MarketPermissions.SALES_READ, legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @GetMapping
    public ResponseEntity<CourseSalesSummaryDto> getSalesSummary(
            @Parameter(description = "Identificador de la cohorte", required = true, example = "COURSE_PROG4_2026")
            @PathVariable String courseId,
            @Parameter(description = "Primer día del período (inclusive)", example = "2026-09-01")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @Parameter(description = "Último día del período (inclusive)", example = "2026-09-30")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @Parameter(description = "ID del usuario desde el Gateway", required = true, example = "201")
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId,
            Authentication authentication
    ) {
        return ResponseEntity.ok(salesSummaryService.getSalesSummary(organizationId, courseId, from, to, userId,
                UserRole.fromAuthorities(authentication.getAuthorities())));
    }
}
