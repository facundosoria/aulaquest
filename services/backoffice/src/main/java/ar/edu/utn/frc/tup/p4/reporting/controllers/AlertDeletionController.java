package ar.edu.utn.frc.tup.p4.reporting.controllers;

import ar.edu.utn.frc.tup.p4.administration.services.audit.ResolveAuditActor;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.LegacyRoles;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import ar.edu.utn.frc.tup.p4.reporting.services.AlertDeletionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Administrator-only logical removal of internal monitoring alerts. */
@RestController
@RequestMapping({"${app.api.private-path:/api/backoffice}/reports/alerts", "/api/reports/alerts"})
@RequiredArgsConstructor
@Tag(name = "Alerts", description = "Internal monitoring alerts")
public class AlertDeletionController {

    /** Command service preserving removed alert records. */
    private final AlertDeletionService alertDeletionService;

    /**
     * Removes an alert from operational lists while preserving its record.
     * @param id alert identifier
     */
    @Operation(summary = "Logically delete alert",
            description = "Preserves the record and threshold. Later breaches may create another alert. ADMIN only.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Alert logically deleted"),
            @ApiResponse(responseCode = "400", description = "Invalid alert UUID",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "Alert missing or already removed",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "403", description = "Caller lacks ADMIN role",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @RequirePermission(value = BackofficePermissions.ALERT_MANAGEMENT_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    @ResolveAuditActor
    public void deleteAlert(@PathVariable final UUID id) {
        alertDeletionService.deleteAlert(id);
    }
}
