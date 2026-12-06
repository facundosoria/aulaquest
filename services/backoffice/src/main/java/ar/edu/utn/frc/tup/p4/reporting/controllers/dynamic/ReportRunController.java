package ar.edu.utn.frc.tup.p4.reporting.controllers.dynamic;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import org.springframework.security.access.prepost.PreAuthorize;
import ar.edu.utn.frc.tup.p4.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.LegacyRoles;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRunRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRunResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.ReportRunService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Controller that runs a dynamic report (US-15). It only validates the
 * request and delegates: the scope and the rules live in the service.
 */
@RestController
@RequestMapping({"${app.api.private-path:/api/backoffice}/reports", "/api/reports"})
@RequiredArgsConstructor
@Tag(name = "Dynamic reports", description = "US-15 - reports built from the metric allow-list")
public class ReportRunController {

    /** Use case that runs the report. */
    private final ReportRunService reportRunService;

    /**
     * Runs a report from a saved template or from an inline definition.
     *
     * @param request template id or inline config, with the page wanted
     * @return one page of rows, the unavailable metrics and the freshness
     */
    @Operation(
            operationId = "runReport",
            summary = "Run a dynamic report",
            description = "Roles: `ADMIN` (active organization required), `PROFESSOR` (own courses only in the "
                    + "active organization), `GESTOR` (active management assignment in the requested course only). "
                    + "The organization is taken from the trusted Gateway context. "
                    + "Send either `template_id` or `config`, never both. Without dates the period is the last "
                    + "30 days; it may cover up to 180. Metrics that cannot be computed today come back in "
                    + "`unavailable_metrics`, without a column. "
                    + "The filters (`include`, `include_any`, `exclude`, `ranges`) and the order (`sort`, "
                    + "by metrics or dimensions, or `order`, by the values of a dimension) apply to every row "
                    + "before the page is cut: `total_elements` counts the rows that match and "
                    + "`unfiltered_elements` the rows of the report. Without them the rows keep the order of "
                    + "the engine, by their dimensions. A dimension sorts by its value as text. A sort on a "
                    + "metric that cannot be computed today changes nothing, and a range on it keeps no row.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "One page of the result",
                    content = @Content(schema = @Schema(implementation = ReportRunResponseDto.class))),
            @ApiResponse(
                    responseCode = "400",
                    description = "Bad Request - unknown metric or dimension, invalid paging, period that ends "
                            + "before it starts, a metric combined with a dimension it does not admit, a null "
                            + "element in a list, or a sort or filter on a key out of the report "
                            + "(`BACKOFFICE_REPORT_FILTER_NOT_ALLOWED`)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "401",
                    description = "Unauthorized - no identity from the Gateway",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "403",
                    description = "Forbidden - insufficient role, or a course the caller may not read",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "404",
                    description = "Not Found - the course is outside the active organization, or the template "
                            + "does not exist or belongs to someone else",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "422",
                    description = "Unprocessable - period over the maximum, too many attempts to read, or a "
                            + "saved template that no longer passes the rules",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PostMapping("/run")
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @RequirePermission(value = BackofficePermissions.REPORTS_READ,
            legacyRoles = {LegacyRoles.ADMIN, LegacyRoles.PROFESSOR, LegacyRoles.GESTOR})
    public ResponseEntity<ReportRunResponseDto> run(@Valid @RequestBody ReportRunRequestDto request) {
        return ResponseEntity.ok(reportRunService.run(request));
    }
}
