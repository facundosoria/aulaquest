package ar.edu.utn.frc.tup.p4.community.stats.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.stats.dtos.GlobalStatsResponse;
import ar.edu.utn.frc.tup.p4.community.stats.services.GlobalStatsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for global community activity indicators for the administration dashboard.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/community}")
@Tag(name = "Stats", description = "Indicadores agregados de actividad de la comunidad")
@SuppressWarnings("PMD.CommentSize")
public class GlobalStatsController {

    /** Global stats service. */
    private final GlobalStatsService globalStatsService;

    /**
     * Constructs the controller.
     *
     * @param pGlobalStatsService global stats service
     */
    public GlobalStatsController(final GlobalStatsService pGlobalStatsService) {
        this.globalStatsService = pGlobalStatsService;
    }

    /**
     * Reads global activity indicators across all cohorts of the caller's organization.
     *
     * @param principal authenticated user principal
     * @return the aggregated global indicators, with null where values cannot be computed
     */
    @GetMapping("/stats/global")
    @RequirePermission(value = "community.audit.read")
    @Operation(summary = "Leer los indicadores globales de actividad de la comunidad")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Indicadores globales, con null si no hay datos"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Rol sin acceso a las estadisticas globales"),
            @ApiResponse(responseCode = "404", description = "Organizacion no encontrada")
    })
    public ResponseEntity<GlobalStatsResponse> globalStats(
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(globalStatsService.globalStats(principal));
    }
}
