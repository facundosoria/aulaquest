package ar.edu.utn.frc.tup.p4.reporting.controllers.dynamic;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.LegacyRoles;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportTemplateDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportTemplateFavoriteRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.services.ReportTemplateService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.security.Principal;
import java.util.List;

/**
 * Controller of the saved templates of the dynamic reports (US-15). All
 * report roles manage their own templates; the service decides what is
 * whose, so the roles only open the door here.
 */
@RestController
@RequestMapping({"${app.api.private-path:/api/backoffice}/reports", "/api/reports"})
@RequiredArgsConstructor
@Tag(name = "Dynamic reports", description = "US-15 - metric catalog and saved templates")
public class ReportTemplateController {

    /** Response code of a caller without the role or without access to the course. */
    private static final String FORBIDDEN = "403";

    /** Use case of the saved templates. */
    private final ReportTemplateService reportTemplateService;

    /**
     * Lists the templates of the caller.
     *
     * @param principal the authenticated caller
     * @return their templates, favorites first and then by name
     */
    @Operation(
            summary = "Templates of the caller",
            description = "Roles: `ADMIN`, `PROFESSOR`, `GESTOR`. The report scope guard checks course-scoped roles. "
                    + "Only the caller's own templates, favorites first: "
                    + "nobody sees the templates of someone else, the ADMIN included. A template whose stored "
                    + "definition names a metric that left the catalog is left out of the list.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Templates owned by the caller",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = ReportTemplateDto.class)))),
            @ApiResponse(
                    responseCode = FORBIDDEN,
                    description = "Forbidden - insufficient role",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @GetMapping("/templates")
    @RequirePermission(value = BackofficePermissions.REPORTS_READ,
            legacyRoles = {LegacyRoles.ADMIN, LegacyRoles.PROFESSOR, LegacyRoles.GESTOR})
    public ResponseEntity<List<ReportTemplateDto>> list(@Parameter(hidden = true) final Principal principal) {
        return ResponseEntity.ok(reportTemplateService.list(principal.getName()));
    }

    /**
     * Saves a template for the caller.
     *
     * @param request the template to save
     * @param principal the authenticated caller, who becomes the owner
     * @param httpRequest the current request, to build the location
     * @return the saved template, with its id
     */
    @Operation(
            summary = "Save a template",
            description = "Roles: `ADMIN`, `PROFESSOR`, `GESTOR`. The report scope guard checks course-scoped "
                    + "roles: PROFESSOR needs a teaching assignment and GESTOR a management assignment. "
                    + "Neither can save platform templates. Metrics and dimensions are a closed list: an "
                    + "unknown one answers 400.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "201",
                    description = "Template saved",
                    content = @Content(schema = @Schema(implementation = ReportTemplateDto.class))),
            @ApiResponse(
                    responseCode = "400",
                    description = "Bad Request - invalid template, unknown metric or dimension",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = FORBIDDEN,
                    description = "Forbidden - the caller may not use the course, or insufficient role",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @PostMapping("/templates")
    @RequirePermission(value = BackofficePermissions.REPORTS_WRITE,
            legacyRoles = {LegacyRoles.ADMIN, LegacyRoles.PROFESSOR, LegacyRoles.GESTOR})
    public ResponseEntity<ReportTemplateDto> create(
            @Valid @RequestBody final ReportTemplateDto request,
            @Parameter(hidden = true) final Principal principal,
            @Parameter(hidden = true) final HttpServletRequest httpRequest) {
        ReportTemplateDto created = reportTemplateService.create(principal.getName(), request);
        URI location = URI.create(httpRequest.getRequestURI() + "/" + created.getId());
        return ResponseEntity.created(location).body(created);
    }

    /**
     * Replaces a template of the caller.
     *
     * @param id template identifier
     * @param request the new definition
     * @param principal the authenticated caller
     * @return the replaced template
     */
    @Operation(
            summary = "Replace a template",
            description = "Roles: `ADMIN`, `PROFESSOR`, `GESTOR`. Only the owner. A template of someone else answers 404, "
                    + "as if it did not exist. The report scope guard checks course-scoped roles for the new course.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Template replaced",
                    content = @Content(schema = @Schema(implementation = ReportTemplateDto.class))),
            @ApiResponse(
                    responseCode = "400",
                    description = "Bad Request - invalid template, unknown metric or dimension",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = FORBIDDEN,
                    description = "Forbidden - the caller may not use the course, or insufficient role",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "404",
                    description = "Not Found - the template does not exist or is not the caller's",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @PutMapping("/templates/{id}")
    @RequirePermission(value = BackofficePermissions.REPORTS_WRITE,
            legacyRoles = {LegacyRoles.ADMIN, LegacyRoles.PROFESSOR, LegacyRoles.GESTOR})
    public ResponseEntity<ReportTemplateDto> update(
            @Parameter(description = "Template identifier", required = true) @PathVariable("id") final Long id,
            @Valid @RequestBody final ReportTemplateDto request,
            @Parameter(hidden = true) final Principal principal) {
        return ResponseEntity.ok(reportTemplateService.update(principal.getName(), id, request));
    }

    /**
     * Deletes a template of the caller.
     *
     * @param id template identifier
     * @param principal the authenticated caller
     * @return an empty response
     */
    @Operation(
            summary = "Delete a template",
            description = "Roles: `ADMIN`, `PROFESSOR`, `GESTOR`. Only the owner, whatever the course of the template. "
                    + "Course-scoped roles are checked by the report scope guard when saving; this action remains owner-only. "
                    + "A template of someone else answers 404.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Template deleted"),
            @ApiResponse(
                    responseCode = FORBIDDEN,
                    description = "Forbidden - insufficient role",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "404",
                    description = "Not Found - the template does not exist or is not the caller's",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @DeleteMapping("/templates/{id}")
    @RequirePermission(value = BackofficePermissions.REPORTS_WRITE,
            legacyRoles = {LegacyRoles.ADMIN, LegacyRoles.PROFESSOR, LegacyRoles.GESTOR})
    public ResponseEntity<Void> delete(
            @Parameter(description = "Template identifier", required = true) @PathVariable("id") final Long id,
            @Parameter(hidden = true) final Principal principal) {
        reportTemplateService.delete(principal.getName(), id);
        return ResponseEntity.noContent().build();
    }

    /**
     * Marks or unmarks a template of the caller as favorite.
     *
     * @param id template identifier
     * @param request the new value of the flag
     * @param principal the authenticated caller
     * @return the updated template
     */
    @Operation(
            summary = "Mark or unmark a favorite",
            description = "Roles: `ADMIN`, `PROFESSOR`, `GESTOR`. Only the owner, without a new course check. "
                    + "Course-scoped roles are checked by the report scope guard when saving; this action remains owner-only. "
                    + "A template of someone else answers 404.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Template updated",
                    content = @Content(schema = @Schema(implementation = ReportTemplateDto.class))),
            @ApiResponse(
                    responseCode = "400",
                    description = "Bad Request - the favorite flag is missing",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = FORBIDDEN,
                    description = "Forbidden - insufficient role",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "404",
                    description = "Not Found - the template does not exist or is not the caller's",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @PatchMapping("/templates/{id}/favorite")
    @RequirePermission(value = BackofficePermissions.REPORTS_READ,
            legacyRoles = {LegacyRoles.ADMIN, LegacyRoles.PROFESSOR, LegacyRoles.GESTOR})
    public ResponseEntity<ReportTemplateDto> updateFavorite(
            @Parameter(description = "Template identifier", required = true) @PathVariable("id") final Long id,
            @Valid @RequestBody final ReportTemplateFavoriteRequestDto request,
            @Parameter(hidden = true) final Principal principal) {
        return ResponseEntity.ok(reportTemplateService.updateFavorite(principal.getName(), id, request.getFavorite()));
    }
}
