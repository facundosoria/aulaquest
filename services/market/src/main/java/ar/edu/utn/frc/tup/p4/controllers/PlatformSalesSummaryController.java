package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.CallerOrganization;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.configs.OpenApiExamples;
import ar.edu.utn.frc.tup.p4.configs.ServiceCallerGuard;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.sales.PlatformSalesSummaryDto;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.PlatformSalesSummaryService;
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
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Controller exposing the sales summary of every course marketplace in the
 * caller's organization, for the global dashboard of Backoffice (issue #272).
 */
@RestController
@RequestMapping("${app.api.private-path:/api/market}/sales/summary")
@RequiredArgsConstructor
@Tag(name = "Platform Sales Summary", description = "Sales summary of every course marketplace in the caller's organization")
public class PlatformSalesSummaryController {

    /**
     * Service building the platform sales summary.
     */
    private final PlatformSalesSummaryService salesSummaryService;

    /**
     * Summarizes what was sold in every course over an optional period.
     *
     * @param from first day of the period (inclusive), optional
     * @param to last day of the period (inclusive), optional
     * @param userId requesting user ID from Gateway
     * @param organizationId organization of the caller, from the gateway
     * @param authentication principal built by the gateway identity filter;
     *     its authorities are the roles
     * @return the sales summary of the platform
     */
    @Operation(
            summary = "Resumen de ventas de toda la plataforma",
            description = "Devuelve, para la organización del solicitante y un período, los mismos totales que el "
                    + "resumen de ventas de un curso "
                    + "sumados sobre todos los cursos: monedas gastadas, compras confirmadas, compras fallidas "
                    + "por motivo, la cantidad de cursos con ventas y las 10 ofertas más vendidas. Cada total es "
                    + "la suma de los resúmenes por curso del mismo período, incluidos los cursos cuyo mercado "
                    + "hoy está deshabilitado. No incluye datos de alumnos. Un período sin compras cerradas vuelve "
                    + "con los contadores en cero y status NO_DATA. Solo ADMIN y GESTOR."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Resumen recuperado con éxito",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = PlatformSalesSummaryDto.class)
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
                    description = "El usuario no es ADMIN ni GESTOR",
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
            )
    })
    @RequirePermission(value = MarketPermissions.PLATFORM_SALES_READ, legacyRoles = {"ADMIN", "GESTOR"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @GetMapping
    public ResponseEntity<PlatformSalesSummaryDto> getPlatformSalesSummary(
            @Parameter(description = "Primer día del período (inclusive)", example = "2026-09-01")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @Parameter(description = "Último día del período (inclusive)", example = "2026-09-30")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @Parameter(description = "ID del usuario desde el Gateway", required = true, example = "usr-admin-001")
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId,
            Authentication authentication
    ) {
        return ResponseEntity.ok(salesSummaryService.getSalesSummary(organizationId, from, to, userId,
                UserRole.fromAuthorities(authentication.getAuthorities())));
    }
}
