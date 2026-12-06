package ar.edu.utn.frc.tup.p4.reporting.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.LegacyRoles;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportDownloadDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportJobResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.PlatformOrganizationSummaryRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportFileNames;
import ar.edu.utn.frc.tup.p4.reporting.services.ReportExportService;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.OrganizationSummaryExportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.UUID;

/**
 * Period report (ORGANIZATION_SUMMARY) of any organization, from a platform
 * session. The Gateway classifies these three routes as platform; the rest
 * of the exports stay organization routes.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/backoffice}/platform/organizations/{organizationId}/summary-exports")
@RequiredArgsConstructor
@Tag(name = "Platform organization summary", description = "Period report of any organization, from the platform")
public class PlatformOrganizationSummaryExportController {

    /** Description of the organization path variable. */
    private static final String ORGANIZATION_DESCRIPTION = "Organization UUID";

    /** Description of the job path variable. */
    private static final String JOB_DESCRIPTION = "Export job UUID";

    /** Stores and starts the summary job. */
    private final OrganizationSummaryExportService organizationSummaryExportService;

    /** Reads the status and the file of the job. */
    private final ReportExportService reportExportService;

    /**
     * Requests the PDF period report of an organization.
     *
     * @param organizationId organization of the report
     * @param request period and language
     * @return the accepted job, 202
     */
    @Operation(
            summary = "Request the period report of an organization",
            description = "Platform session only, with `backoffice.platform-org-reports.read` (legacy: `ADMIN`). "
                    + "The body names only the period (`from`, `to`, both included, at most 366 days, not in the "
                    + "future) and an optional `language` (`es`, `en`, `pt`). Cohorts are paginated in a single "
                    + "pass from course-service (`GET /api/course/course-cohorts/by-organization`, including "
                    + "`settings`) with the organization's service token, filtered by period, enriched with "
                    + "server-side roster counts, and rendered in PDF with the organization logo (SYS-07 or T01 "
                    + "fallback), 2x4 KPIs, diagonal organization watermark and localized table/date labels.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "202", description = "Job accepted",
                    content = @Content(schema = @Schema(implementation = ExportJobResponseDto.class))),
            @ApiResponse(responseCode = "400", description = "Invalid period, or more than 200 courses in it",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "403", description = "Without the platform permission, or from an "
                    + "organization session",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "Unknown organization",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "422", description = "No course in the period (`BACKOFFICE_EXPORT_NO_DATA`)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "503", description = "course-service could not answer, returned inconsistent "
                    + "catalog data, or course verification is off (`SERVICE_UNAVAILABLE`); no job is created",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @PostMapping
    @RequirePermission(value = BackofficePermissions.PLATFORM_ORGANIZATION_REPORTS_READ, legacyRoles = {LegacyRoles.ADMIN},
            sensitive = true)
    public ResponseEntity<ExportJobResponseDto> requestExport(
            @Parameter(description = ORGANIZATION_DESCRIPTION, required = true)
            @PathVariable("organizationId") final UUID organizationId,
            @Valid @RequestBody final PlatformOrganizationSummaryRequestDto request) {
        final ExportJobResponseDto response =
                organizationSummaryExportService.requestPlatformExport(organizationId, request);
        final URI location = URI.create(OrganizationSummaryExportService.platformExportsPath(organizationId)
                + response.getJobId());
        return ResponseEntity.status(HttpStatus.ACCEPTED).location(location).body(response);
    }

    /**
     * Status of a report the caller requested here.
     *
     * @param organizationId organization of the report
     * @param jobId export job
     * @return the job
     */
    @Operation(summary = "Get the status of an organization period report",
            description = "Only the platform reports the caller requested; any other job is 404.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Export job metadata",
                    content = @Content(schema = @Schema(implementation = ExportJobResponseDto.class))),
            @ApiResponse(responseCode = "403", description = "Without the platform permission",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "Not a platform report of the caller",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @GetMapping("/{jobId}")
    @RequirePermission(value = BackofficePermissions.PLATFORM_ORGANIZATION_REPORTS_READ, legacyRoles = {LegacyRoles.ADMIN})
    public ResponseEntity<ExportJobResponseDto> getExportJob(
            @Parameter(description = ORGANIZATION_DESCRIPTION, required = true)
            @PathVariable("organizationId") final UUID organizationId,
            @Parameter(description = JOB_DESCRIPTION, required = true)
            @PathVariable("jobId") final UUID jobId) {
        return ResponseEntity.ok(reportExportService.getPlatformSummaryJob(organizationId, jobId));
    }

    /**
     * PDF of a report the caller requested here.
     *
     * @param organizationId organization of the report
     * @param jobId export job
     * @return the file
     */
    @Operation(summary = "Download an organization period report",
            description = "Only the platform reports the caller requested; any other job is 404.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "The PDF",
                    content = @Content(mediaType = "application/pdf")),
            @ApiResponse(responseCode = "400", description = "The report is not ready or failed",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "403", description = "Without the platform permission",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "Not a platform report of the caller",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "410", description = "The download link expired",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @GetMapping("/{jobId}/download")
    @RequirePermission(value = BackofficePermissions.PLATFORM_ORGANIZATION_REPORTS_READ, legacyRoles = {LegacyRoles.ADMIN},
            sensitive = true)
    public ResponseEntity<byte[]> downloadExport(
            @Parameter(description = ORGANIZATION_DESCRIPTION, required = true)
            @PathVariable("organizationId") final UUID organizationId,
            @Parameter(description = JOB_DESCRIPTION, required = true)
            @PathVariable("jobId") final UUID jobId) {
        final ExportDownloadDto download = reportExportService.downloadPlatformSummary(organizationId, jobId);
        final String safeName = ExportFileNames.safeForHeader(download.getFileName());
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + safeName + "\"")
                .header(HttpHeaders.CONTENT_TYPE, download.getContentType())
                .body(download.getContent());
    }
}
