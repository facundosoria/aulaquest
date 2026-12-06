package ar.edu.utn.frc.tup.p4.administration.controllers.audit;

import ar.edu.utn.frc.tup.p4.administration.services.audit.ResolveAuditActor;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.common.dtos.BackofficeProblemSchema;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.LegacyRoles;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportDownloadDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.UsersAuditPdfRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportFileNames;
import ar.edu.utn.frc.tup.p4.reporting.services.UsersAuditPdfService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * PDF of the users and access history. The history lives in users-service and
 * the audit screen reads it; this endpoint prints what the screen shows with
 * the cover and the table of the other Backoffice reports.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/backoffice}/audit/users")
@RequiredArgsConstructor
@Tag(name = "Audit", description = "Organization audit trail")
public class UsersAuditExportController {

    /** Prints the history. */
    private final UsersAuditPdfService usersAuditPdfService;

    /**
     * Prints the users and access history the administrator is looking at.
     *
     * @param request rows, period and filters as the audit screen shows them
     * @return the PDF file
     */
    @Operation(
            summary = "Print the users and access history as a PDF",
            description = "Role: `ADMIN` (`backoffice.audit.read`). Receives the rows the audit screen "
                    + "shows (texts already worded, at most 1000) with the period and the filters, and "
                    + "returns the PDF with the organization cover. Identifiers left in a cell are "
                    + "redacted. The export is recorded in the organization audit.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "PDF file",
                    content = @Content(mediaType = "application/pdf")),
            @ApiResponse(responseCode = "400",
                    description = "Bad Request - no rows list, more than 1000 rows or a text too long",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = BackofficeProblemSchema.class))),
            @ApiResponse(responseCode = "401", description = "Unauthorized - missing or invalid gateway identity",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = BackofficeProblemSchema.class))),
            @ApiResponse(responseCode = "403", description = "Forbidden - the caller cannot read the audit",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = BackofficeProblemSchema.class)))
    })
    @RequirePermission(value = BackofficePermissions.AUDIT_READ, legacyRoles = {LegacyRoles.ADMIN})
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @ResolveAuditActor
    @PostMapping("/export")
    public ResponseEntity<byte[]> exportUsersAudit(@Valid @RequestBody final UsersAuditPdfRequestDto request) {
        final ExportDownloadDto download = usersAuditPdfService.export(request);
        final String safeName = ExportFileNames.safeForHeader(download.getFileName());
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + safeName + "\"")
                .header(HttpHeaders.CONTENT_TYPE, download.getContentType())
                .cacheControl(CacheControl.noStore())
                .body(download.getContent());
    }
}
