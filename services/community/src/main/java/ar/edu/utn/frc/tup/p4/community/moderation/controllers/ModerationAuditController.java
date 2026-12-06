package ar.edu.utn.frc.tup.p4.community.moderation.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationAuditListRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationAuditPageResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ModerationAuditQueryService;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller that exposes the moderation history of a cohort.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/community}")
@Tag(name = "Moderation", description = "Endpoints de reportes y moderacion de contenido")
@SuppressWarnings("PMD.CommentSize")
public class ModerationAuditController {

    /** Moderation history query service. */
    private final ModerationAuditQueryService queryService;

    /**
     * Constructs the controller with its domain service.
     *
     * @param pQueryService moderation history query service
     */
    public ModerationAuditController(final ModerationAuditQueryService pQueryService) {
        this.queryService = pQueryService;
    }

    /**
     * Lists one page of the moderation history of a cohort, newest first.
     *
     * @param cohortId identifier of the cohort whose history is read
     * @param request optional filters and pagination parameters
     * @param principal authenticated user principal
     * @return the page of audit entries with the total matching the filters
     */
    @GetMapping("/cohorts/{cohortId}/moderation-audit")
    @RequirePermission(value = "community.audit.read")
    @Operation(summary = "Consultar el historial de moderacion de una cohorte")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Pagina del historial con el total filtrado"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Rol sin permiso para ver el historial"),
            @ApiResponse(responseCode = "404", description = "Comunidad no encontrada"),
            @ApiResponse(responseCode = "422", description = "Parametros invalidos")
    })
    public ResponseEntity<ModerationAuditPageResponse> listAudit(
            @PathVariable final UUID cohortId,
            @Valid @ParameterObject final ModerationAuditListRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(queryService.list(cohortId, request, principal));
    }
}
