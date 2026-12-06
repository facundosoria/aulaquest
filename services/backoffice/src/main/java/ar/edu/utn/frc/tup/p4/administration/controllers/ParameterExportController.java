package ar.edu.utn.frc.tup.p4.administration.controllers;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterExportType;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterExportService;
import ar.edu.utn.frc.tup.p4.administration.services.audit.ResolveAuditActor;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.LegacyRoles;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportDownloadDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * Download of the parameters catalog in every registered format. It shares the
 * base path of {@link ParameterController}; the literal {@code /export} wins
 * over its path variable, and the file holds what the catalog tab lists.
 */
@RestController
@RequestMapping({"${app.api.private-path:/api/backoffice}/parameters", "/api/administration/parameters"})
@RequiredArgsConstructor
@Tag(name = "Parameters", description = "Current catalog and mutation of global parameters")
public class ParameterExportController {

    /** Use case of the parameters files. */
    private final ParameterExportService parameterExportService;

    /** Registered formats, to read and validate the format parameter. */
    private final ExportFileWriters fileWriters;

    /**
     * Downloads the parameters of one tab of the catalog.
     *
     * @param type tab to download: SYSTEM or COURSE; case does not matter
     * @param format file format, CSV when absent; case does not matter
     * @return the file
     */
    @Operation(
            summary = "Download the parameters of a catalog tab",
            description = "Role: `ADMIN`. The same parameters the catalog tab lists for the caller's "
                    + "organization (or the platform), whatever their status: key, name, description, value, "
                    + "version, status, consumers and last update, in the order of the screen. `type` is "
                    + "`SYSTEM` or `COURSE` and is required. `format` is one of the registered formats "
                    + "(CSV, PDF, XLSX), case-insensitive, CSV by default. The file never carries who "
                    + "changed a parameter.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Parameters file (CSV, PDF or XLSX)",
                    content = {
                            @Content(mediaType = "text/csv"),
                            @Content(mediaType = "application/pdf"),
                            @Content(mediaType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                    }),
            @ApiResponse(
                    responseCode = "400",
                    description = "Bad Request - missing or unknown type, or unknown format",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "403",
                    description = "Forbidden - the caller is not an ADMIN",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping("/export")
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @RequirePermission(value = BackofficePermissions.PARAMETERS_READ, legacyRoles = {LegacyRoles.ADMIN}, sensitive = true)
    @ResolveAuditActor
    public ResponseEntity<byte[]> exportParameters(
            @Parameter(description = "Catalog tab: SYSTEM or COURSE", required = true)
            @RequestParam(name = "type", required = false) final String type,
            @Parameter(description = "File format: CSV (default), PDF or XLSX")
            @RequestParam(name = "format", required = false) final String format) {
        return fileResponse(parameterExportService.export(typeOf(type), formatOf(format)));
    }

    // The tab is required: there is no default, so a missing one is a 400.
    private static ParameterExportType typeOf(final String type) {
        return ParameterExportType.parse(type).orElseThrow(() -> new IllegalArgumentException(
                "type must be one of " + Arrays.stream(ParameterExportType.values())
                        .map(Enum::name)
                        .collect(Collectors.joining(", "))));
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
