package ar.edu.utn.frc.tup.p4.reporting.controllers.kpi;

import ar.edu.utn.frc.tup.p4.administration.services.audit.ResolveAuditActor;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.LegacyRoles;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportDownloadDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;
import ar.edu.utn.frc.tup.p4.reporting.services.CsatKpiExportService;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportFileNames;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportFileWriters;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.stream.Collectors;

/**
 * Downloads of the CSAT KPIs (HU22) in every registered format. Same doors as
 * {@link CsatKpiController}; which course a PROFESSOR may read is decided in
 * the service, and the file holds exactly what the screen shows.
 */
@RestController
@RequestMapping({"${app.api.private-path:/api/backoffice}/reports", "/api/reports"})
@RequiredArgsConstructor
@Tag(name = "KPIs", description = "HU13 - CSAT KPIs")
public class CsatKpiExportController {

    /** Use case of the CSAT KPI files. */
    private final CsatKpiExportService csatKpiExportService;

    /** Registered formats, to read and validate the format parameter. */
    private final ExportFileWriters fileWriters;

    /**
     * Downloads the CSAT KPIs of a course.
     *
     * @param courseId course identifier
     * @param format file format, CSV when absent; case does not matter
     * @return the file
     */
    @Operation(
            summary = "Download the CSAT KPIs of a course",
            description = "Roles: `ADMIN`, `PROFESSOR` (own course only). One row with the same values the "
                    + "course view shows: below PAR-18 answers or with the survey still open, only the state "
                    + "and the number of answers. `format` is one of the registered formats (CSV, PDF, XLSX), "
                    + "case-insensitive, CSV by default. The file name never carries the course id.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "KPI file of the course (CSV, PDF or XLSX)",
                    content = {
                            @Content(mediaType = "text/csv"),
                            @Content(mediaType = "application/pdf"),
                            @Content(mediaType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                    }),
            @ApiResponse(
                    responseCode = "400",
                    description = "Bad Request - unknown format or invalid course identifier",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "403",
                    description = "Forbidden - teacher not assigned to the course or insufficient role",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping("/courses/{courseId}/kpis/export")
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @RequirePermission(value = BackofficePermissions.CSAT_READ, legacyRoles = {LegacyRoles.ADMIN, LegacyRoles.PROFESSOR},
            sensitive = true)
    @ResolveAuditActor
    public ResponseEntity<byte[]> exportCourseKpis(
            @Parameter(description = "Course identifier", required = true)
            @PathVariable("courseId") final String courseId,
            @Parameter(description = "File format: CSV (default), PDF or XLSX")
            @RequestParam(name = "format", required = false) final String format) {
        if (courseId == null || courseId.isBlank()) {
            throw new IllegalArgumentException("Course ID must not be null or blank");
        }
        return fileResponse(csatKpiExportService.exportCourse(courseId, formatOf(format)));
    }

    /**
     * Downloads the platform CSAT KPIs: consolidated, then one row per course.
     *
     * @param format file format, CSV when absent; case does not matter
     * @return the file
     */
    @Operation(
            summary = "Download the platform CSAT KPIs",
            description = "Role: `ADMIN` only. The consolidated row first, then one row per course sorted by "
                    + "course id and never ranked, with the same visibility rules as the platform view. "
                    + "`format` is one of the registered formats (CSV, PDF, XLSX), case-insensitive, CSV by "
                    + "default.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Platform KPI file (CSV, PDF or XLSX)",
                    content = {
                            @Content(mediaType = "text/csv"),
                            @Content(mediaType = "application/pdf"),
                            @Content(mediaType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                    }),
            @ApiResponse(
                    responseCode = "400",
                    description = "Bad Request - unknown format",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "403",
                    description = "Forbidden - the caller is not an ADMIN",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping("/platform/kpis/export")
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @RequirePermission(value = BackofficePermissions.CSAT_PLATFORM_READ, legacyRoles = {LegacyRoles.ADMIN},
            sensitive = true)
    public ResponseEntity<byte[]> exportPlatformKpis(
            @Parameter(description = "File format: CSV (default), PDF or XLSX")
            @RequestParam(name = "format", required = false) final String format) {
        return fileResponse(csatKpiExportService.exportPlatform(formatOf(format)));
    }

    // Absent means CSV; anything else must name a registered format.
    private ExportFormat formatOf(final String format) {
        if (format == null || format.isBlank()) {
            return ExportFormat.CSV;
        }
        return fileWriters.parse(format).orElseThrow(() -> new IllegalArgumentException(
                "format must be one of " + fileWriters.supported().stream()
                        .map(Enum::name)
                        .collect(Collectors.joining(", "))));
    }

    private static ResponseEntity<byte[]> fileResponse(final ExportDownloadDto download) {
        final String safeName = ExportFileNames.safeForHeader(download.getFileName());
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + safeName + "\"")
                .header(HttpHeaders.CONTENT_TYPE, download.getContentType())
                .cacheControl(CacheControl.noStore())
                .body(download.getContent());
    }
}
