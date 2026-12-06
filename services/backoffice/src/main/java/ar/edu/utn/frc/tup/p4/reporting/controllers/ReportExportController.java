package ar.edu.utn.frc.tup.p4.reporting.controllers;

import ar.edu.utn.frc.tup.p4.administration.services.audit.ResolveAuditActor;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.LegacyRoles;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportDownloadDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportJobResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportType;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportFileNames;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.OrganizationSummaryExportService;
import ar.edu.utn.frc.tup.p4.reporting.services.ReportExportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.UUID;

/**
 * Controller for asynchronous report exports and downloads (HU09).
 */
@RestController
@RequestMapping({"${app.api.private-path:/api/backoffice}/reports/exports", "/api/reports/exports"})
@RequiredArgsConstructor
@Tag(name = "Report exports", description = "HU09 - Export of reports to CSV and secure download")
public class ReportExportController {

    /** Service handling report exports and secure downloads. */
    private final ReportExportService reportExportService;

    /** Organization summary of the session's organization. */
    private final OrganizationSummaryExportService organizationSummaryExportService;

    /**
     * Triggers an asynchronous report export job.
     *
     * @param request configuration payload
     * @return created export job metadata with 202 Accepted
     */
    @Operation(
            summary = "Request report export",
            description = "Roles: `ADMIN`, `PROFESSOR`. Initiates async export and emits EXPORT_READY. "
                    + "`AI_CONSUMPTION_METRICS` is rejected with 501 until T07 consumption data is integrated. "
                    + "`PARAMETERS_AUDIT` reads the organization's audit_entry with the filters and order of GET "
                    + "/audit, leaving REPORT_EXPORTED out unless event_type asks for it. Its columns are worded: "
                    + "Fecha, Evento, Tipo, Recurso, Antes, Después, Motivo, Responsable, in the language of the "
                    + "request. Its author prefers the historical name, then the directory, then "
                    + "\"Responsable no identificado\" (or \"Sistema\" / \"Servicio\"). "
                    + "Optional filters: resource, actor_id, event_type, entity_type, course_id, q, sort, from, to; "
                    + "course_id inside filters narrows the audit; the top-level course_id is ignored. "
                    + "`filters` on any other type is rejected with 400. "
                    + "`DYNAMIC_METRICS` runs a dynamic report (POST /reports/run) and writes all its rows: send "
                    + "exactly one of `config` (the definition) or `template_id` (a template of the caller). The "
                    + "course comes from the definition (none = the whole platform, ADMIN only) and the period is "
                    + "resolved when the export is requested. `config` and `template_id` on any other type are "
                    + "rejected with 400. A report that has no rows is refused with 422 `BACKOFFICE_EXPORT_NO_DATA` "
                    + "before the job is created, whatever the format. Every PDF carries the organization logo "
                    + "(from SYS-07, or fallback to T01 users-service when SYS-07 is missing or unreadable as PNG), "
                    + "a title, a description, the generation date, summary KPIs and a footer with the page number. "
                    + "`ORGANIZATION_SUMMARY` (PDF only) lists the courses of one organization in a period: send "
                    + "`organization_summary` (`from`, `to`, `courses`, at most 200), renders operational Day-0/Day-1 "
                    + "columns, 2x4 KPIs, the diagonal organization watermark and localized table/date texts "
                    + "according to `language` (`es`, `en`, `pt`). Enrolled student counts are resolved server-side "
                    + "from `reporting.cohort_roster` (client values are ignored). An organization session needs "
                    + "`backoffice.org-reports.read` and exports its own organization (`organization_id` may only "
                    + "repeat it); a platform session uses POST /platform/organizations/{organizationId}/"
                    + "summary-exports instead and is refused here with 403. Each course that "
                    + "falls in the period is read from course-service under that organization: one that is not "
                    + "there is refused with 403 `ORGANIZATION_MISMATCH`, and the PDF prints the enriched metadata "
                    + "course-service answers, not the ones sent. With "
                    + "`reporting.organization-summary.course-verification=off` the courses are printed as sent, "
                    + "with a note that says so.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "202",
                    description = "Export job accepted and queued for processing",
                    content = @Content(schema = @Schema(implementation = ExportJobResponseDto.class))),
            @ApiResponse(
                    responseCode = "400",
                    description = "Bad Request - invalid request payload; course_id is mandatory for "
                            + "COHORT_SUMMARY, TEACHER_PANEL and STUDENTS_AT_RISK; filters is only for "
                            + "PARAMETERS_AUDIT and filters.from must not be after filters.to; a DYNAMIC_METRICS "
                            + "definition that breaks the report rules (unknown metric or dimension, none computable, "
                            + "both or neither of config and template_id, a period that ends before it starts, a "
                            + "course_id that differs from the definition); an ORGANIZATION_SUMMARY that is not a PDF, "
                            + "without organization_summary, or with an invalid period or more than 200 courses",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "403",
                    description = "Forbidden - caller lacks access to the requested scope; "
                            + "PARAMETERS_AUDIT is ADMIN-only; a DYNAMIC_METRICS course the caller may not read; "
                            + "ORGANIZATION_SUMMARY from a platform session or without backoffice.org-reports.read, "
                            + "or `ORGANIZATION_MISMATCH` "
                            + "when organization_id is not the session's or a course is not of the organization",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "404",
                    description = "Not Found - the DYNAMIC_METRICS template does not exist or belongs to someone else; "
                            + "the ORGANIZATION_SUMMARY organization is unknown",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "422",
                    description = "Unprocessable - the report has no rows to export (`BACKOFFICE_EXPORT_NO_DATA`, "
                            + "checked before any job exists, for CSV, PDF and XLSX); the DYNAMIC_METRICS period is "
                            + "out of the limits, or the saved template no longer passes the report rules; an "
                            + "ORGANIZATION_SUMMARY with no course in the period",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "500",
                    description = "Internal Server Error",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "503",
                    description = "Service Unavailable (`SERVICE_UNAVAILABLE`) - course-service could not verify the "
                            + "ORGANIZATION_SUMMARY courses (down, a rejected service token, or a 404 that does not match "
                            + "a recognized cohort resource error); no job is created",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "501",
                    description = "Not Implemented - AI_CONSUMPTION_METRICS export is not available yet; no job is created",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @PostMapping
    @RequirePermission(value = BackofficePermissions.REPORTS_WRITE, legacyRoles = {LegacyRoles.ADMIN, LegacyRoles.PROFESSOR},
            sensitive = true)
    @ResolveAuditActor
    public ResponseEntity<ExportJobResponseDto> requestExport(
            @Valid @RequestBody final ExportRequestDto request) {
        final ExportJobResponseDto response = request.getExportType() == ExportType.ORGANIZATION_SUMMARY
                ? organizationSummaryExportService.requestExport(request)
                : reportExportService.requestExport(request);
        final URI location = URI.create("/api/backoffice/reports/exports/" + response.getJobId());
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .location(location)
                .body(response);
    }

    /**
     * Gets current status and details of an export job.
     *
     * @param id export job identifier
     * @return export job metadata
     */
    @Operation(
            summary = "Get export job status",
            description = "Roles: `ADMIN`, `PROFESSOR` (requester only). Returns current execution status.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Export job metadata",
                    content = @Content(schema = @Schema(implementation = ExportJobResponseDto.class))),
            @ApiResponse(
                    responseCode = "403",
                    description = "Forbidden - caller cannot access this export job",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "404",
                    description = "Not Found - export job does not exist",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @GetMapping("/{id}")
    @RequirePermission(value = BackofficePermissions.REPORTS_READ, legacyRoles = {LegacyRoles.ADMIN, LegacyRoles.PROFESSOR})
    public ResponseEntity<ExportJobResponseDto> getExportJob(
            @Parameter(description = "Export job UUID", required = true)
            @PathVariable("id") final UUID id) {
        final ExportJobResponseDto response = reportExportService.getExportJob(id);
        return ResponseEntity.ok(response);
    }

    /**
     * Securely downloads the generated report file.
     *
     * @param id export job identifier
     * @return binary report file stream
     */
    @Operation(
            summary = "Download exported report",
            description = "Roles: `ADMIN`, `PROFESSOR` (requester only). Downloads generated report file (CSV, PDF, or XLSX).")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Exported report file content (CSV, PDF, or XLSX)",
                    content = {
                            @Content(mediaType = "text/csv"),
                            @Content(mediaType = "application/pdf"),
                            @Content(mediaType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                    }),
            @ApiResponse(
                    responseCode = "400",
                    description = "Bad Request - export is not ready or failed",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "403",
                    description = "Forbidden - caller cannot download this export",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "404",
                    description = "Not Found - export job does not exist",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "410",
                    description = "Gone - export download link has expired (24h limit)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @GetMapping("/{id}/download")
    @RequirePermission(value = BackofficePermissions.REPORTS_READ, legacyRoles = {LegacyRoles.ADMIN, LegacyRoles.PROFESSOR},
            sensitive = true)
    public ResponseEntity<byte[]> downloadExport(
            @Parameter(description = "Export job UUID", required = true)
            @PathVariable("id") final UUID id) {
        final ExportDownloadDto download = reportExportService.downloadExport(id);
        final String safeName = ExportFileNames.safeForHeader(download.getFileName());
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + safeName + "\"")
                .header(HttpHeaders.CONTENT_TYPE, download.getContentType())
                .body(download.getContent());
    }
}
