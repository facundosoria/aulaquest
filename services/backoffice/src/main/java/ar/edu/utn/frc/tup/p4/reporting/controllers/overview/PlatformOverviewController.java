package ar.edu.utn.frc.tup.p4.reporting.controllers.overview;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.configs.security.LegacyRoles;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import ar.edu.utn.frc.tup.p4.reporting.dtos.overview.PlatformOverviewDto;
import ar.edu.utn.frc.tup.p4.reporting.services.PlatformOverviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Controller of the platform overview of the global dashboard (B3,
 * tpi-backoffice#250). It only opens the door; the scope and PAR-18 are
 * applied by the service.
 */
@RestController
@RequestMapping({"${app.api.private-path:/api/backoffice}/reports", "/api/reports"})
@RequiredArgsConstructor
@Tag(name = "Dashboards", description = "B3 - Platform overview of the global dashboard")
public class PlatformOverviewController {

    /** Use case of the platform overview. */
    private final PlatformOverviewService platformOverviewService;

    /**
     * Returns the snapshot of the platform.
     *
     * @return risk, recent activity, approval and open alerts, aggregated only
     */
    @Operation(
            summary = "Platform overview",
            description = "Role: `ADMIN` only. Aggregates only: no student, course id or course name. Every "
                    + "block carries a `status`: `AVAILABLE`, `NO_DATA` (nothing to compute yet, values null, "
                    + "never zero) or `INSUFFICIENT_SAMPLE` (fewer students than PAR-18, values null). The "
                    + "risk is counted per enrollment (student in a course); the active students are "
                    + "distinct students by their last activity; the approval rate is passed over resolved "
                    + "challenges. Open alerts are always shown: zero is a real value.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Snapshot of the platform",
                    content = @Content(schema = @Schema(implementation = PlatformOverviewDto.class))),
            @ApiResponse(
                    responseCode = "403",
                    description = "Forbidden - the caller is not an ADMIN",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "500",
                    description = "Internal Server Error",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping("/platform/overview")
    @RequirePermission(value = BackofficePermissions.OVERVIEW_READ, legacyRoles = {LegacyRoles.ADMIN})
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    public ResponseEntity<PlatformOverviewDto> getPlatformOverview() {
        return ResponseEntity.ok(platformOverviewService.getOverview());
    }
}
