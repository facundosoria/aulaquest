package ar.edu.utn.frc.tup.p4.community.stats.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.stats.dtos.CohortStatsResponse;
import ar.edu.utn.frc.tup.p4.community.stats.services.CohortStatsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for the activity indicators of a cohort community.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/community}")
@Tag(name = "Stats", description = "Indicadores agregados de actividad de una cohorte")
@SuppressWarnings("PMD.CommentSize")
public class CohortStatsController {

    /** Stats service. */
    private final CohortStatsService statsService;

    /**
     * Constructs the controller.
     *
     * @param pStatsService stats service
     */
    public CohortStatsController(final CohortStatsService pStatsService) {
        this.statsService = pStatsService;
    }

    /**
     * Reads the activity indicators of a cohort community.
     *
     * @param cohortId cohort to measure
     * @param principal authenticated user principal
     * @return the aggregated indicators, with null where a value cannot be computed
     */
    @GetMapping("/cohorts/{cohortId}/stats")
    @RequirePermission(value = "community.audit.read")
    @Operation(summary = "Leer los indicadores agregados de actividad de una cohorte")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Indicadores, con null donde no se puede calcular"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Rol sin acceso a las estadisticas de la cohorte"),
            @ApiResponse(responseCode = "404", description = "Comunidad no encontrada")
    })
    public ResponseEntity<CohortStatsResponse> stats(
            @PathVariable final UUID cohortId,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(statsService.stats(cohortId, principal));
    }
}
