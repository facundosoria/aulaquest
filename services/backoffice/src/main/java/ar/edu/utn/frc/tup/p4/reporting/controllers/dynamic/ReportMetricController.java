package ar.edu.utn.frc.tup.p4.reporting.controllers.dynamic;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.LegacyRoles;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetricInfoDto;
import ar.edu.utn.frc.tup.p4.reporting.services.ReportMetricCatalogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Controller of the metric catalog of the dynamic reports (US-15). Both roles
 * that can build a report read it, to know what they may ask for.
 */
@RestController
@RequestMapping({"${app.api.private-path:/api/backoffice}/reports", "/api/reports"})
@RequiredArgsConstructor
@Tag(name = "Dynamic reports", description = "US-15 - metric catalog and saved templates")
public class ReportMetricController {

    /** Use case of the metric catalog. */
    private final ReportMetricCatalogService reportMetricCatalogService;

    /**
     * Lists the metrics a dynamic report can compute.
     *
     * @return every metric with its source and availability
     */
    @Operation(
            summary = "Metric catalog",
            description = "Roles: `ADMIN`, `PROFESSOR`, `GESTOR`. This catalog contains no course data. "
                    + "Report execution is course-authorized separately. Closed allow-list: free expressions are never "
                    + "accepted. Each entry names the theme that supplies the metric and whether it is "
                    + "`AVAILABLE`, `AWAITING_CONTRACT` (waits for the contract with that theme) or "
                    + "`NOT_PROVIDED` (the source does not supply it).")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Every metric with its source and availability",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = ReportMetricInfoDto.class)))),
            @ApiResponse(
                    responseCode = "403",
                    description = "Forbidden - insufficient role",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "500",
                    description = "Internal Server Error",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @GetMapping("/metrics")
    @RequirePermission(value = BackofficePermissions.REPORTS_READ,
            legacyRoles = {LegacyRoles.ADMIN, LegacyRoles.PROFESSOR, LegacyRoles.GESTOR})
    public ResponseEntity<List<ReportMetricInfoDto>> listMetrics() {
        return ResponseEntity.ok(reportMetricCatalogService.listMetrics());
    }
}
