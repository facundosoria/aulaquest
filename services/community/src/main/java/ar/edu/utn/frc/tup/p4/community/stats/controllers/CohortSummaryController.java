package ar.edu.utn.frc.tup.p4.community.stats.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.stats.dtos.CohortSummaryResponse;
import ar.edu.utn.frc.tup.p4.community.stats.services.CohortSummaryService;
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
 * REST controller for the public activity summary of a cohort community.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/community}")
@Tag(name = "Stats", description = "Indicadores agregados de actividad de una cohorte")
@SuppressWarnings("PMD.CommentSize")
public class CohortSummaryController {

    /** Summary service. */
    private final CohortSummaryService summaryService;

    /**
     * Constructs the controller.
     *
     * @param pSummaryService summary service
     */
    public CohortSummaryController(final CohortSummaryService pSummaryService) {
        this.summaryService = pSummaryService;
    }

    /**
     * Reads the public activity summary of a cohort community.
     *
     * @param cohortId cohort to measure
     * @param principal authenticated user principal
     * @return the summary counters
     */
    @GetMapping("/cohorts/{cohortId}/summary")
    @RequirePermission(value = "community.cohort.read")
    @Operation(summary = "Leer el resumen de actividad de una cohorte para miembros")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Publicaciones, participantes, preguntas sin responder, "
                    + "mediana de primera respuesta (null si no es calculable) y activos en 7 dias; sin datos de staff"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Usuario sin membresia en la cohorte"),
            @ApiResponse(responseCode = "404", description = "Comunidad no encontrada")
    })
    public ResponseEntity<CohortSummaryResponse> summary(
            @PathVariable final UUID cohortId,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(summaryService.summary(cohortId, principal));
    }
}
