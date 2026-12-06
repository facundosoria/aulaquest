package ar.edu.utn.frc.tup.p4.administration.controllers.audit;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditPageDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditQueryDto;
import ar.edu.utn.frc.tup.p4.administration.services.AdministrativeAuditQueryService;
import ar.edu.utn.frc.tup.p4.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.LegacyRoles;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Administrative audit trail for the ADMIN (HU03, FX-03). Thin layer: the
 * Backoffice serves its own actions, because T01 only exposes the history of
 * its own records and has no service scope to read it.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/backoffice}/audit")
@RequiredArgsConstructor
@Tag(name = "Audit", description = "Administrative audit history of the Backoffice")
public class AdministrativeAuditController {

    /**
     * Reader of the audit the Backoffice keeps.
     */
    private final AdministrativeAuditQueryService auditQueryService;

    /**
     * Lists one page of the administrative audit history.
     *
     * @param query optional filters and pagination
     * @return one page of the history, newest first
     */
    @Operation(
            summary = "Administrative audit history",
            description = "Reads administration.audit_entry for the current organization. Filters combine with AND: "
                    + "resource (exact entity key), actorId, eventType and entityType (repeatable or comma separated), "
                    + "courseId (UUID), and inclusive from/to instants. q matches literal partial text in the key, "
                    + "historical entity label, actor name and reason, ignoring case but not accents. "
                    + "sort accepts occurred_at, entity_key, entity_name, actor_name, event_type and entity_type "
                    + "with optional ,asc or ,desc; default occurred_at,desc. Names ignore case; actor nulls "
                    + "are last in both directions. Ties use occurred_at desc, id desc. All sorting, filtering "
                    + "and paging happen in the database; sort_applied is always true. "
                    + "limit is 1..100 (default 50). Entries include stored before/after snapshots, reason, "
                    + "actor_name, course_id, role and correlation_id. ADMIN only, organization scope.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Page of the history {items, total, next_offset}"),
            @ApiResponse(
                    responseCode = "400",
                    description = "Invalid filter, such as a date that is not ISO-8601 or a limit out of range",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "401",
                    description = "No Gateway identity",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "403",
                    description = "Role without permission",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePermission(value = BackofficePermissions.AUDIT_READ, legacyRoles = {LegacyRoles.ADMIN})
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @GetMapping
    public AuditPageDto findAuditEvents(@Valid @ParameterObject AuditQueryDto query) {
        return auditQueryService.findAuditEvents(query);
    }
}
