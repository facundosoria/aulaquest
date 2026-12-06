package ar.edu.utn.frc.tup.p4.reporting.controllers;

import ar.edu.utn.frc.tup.p4.administration.services.audit.ResolveAuditActor;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.LegacyRoles;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.ManualAlertRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.ManualAlertResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.services.ManualAlertService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Manual alerts (#11865, HU23): a teacher or ADMIN writes a message for the
 * students of one course, and each student gets a notice through the outbox,
 * with the event of "Notificar alumnos" (MANUAL_STUDENT_NOTICE_REQUESTED).
 * Catalogue permissions gate the endpoints; the course scope of a non-ADMIN
 * caller is still checked by the service through the report scope resolver.
 */
@RestController
@RequestMapping({"${app.api.private-path:/api/backoffice}/reports/alerts/manual", "/api/reports/alerts/manual"})
@RequiredArgsConstructor
@Tag(name = "Manual alerts", description = "Alerts a teacher or ADMIN sends to students of one course (HU23)")
public class ManualAlertController {

    /** HTTP 400 status code string. */
    private static final String STATUS_BAD_REQUEST = "400";
    /** HTTP 403 status code string. */
    private static final String STATUS_FORBIDDEN = "403";
    /** HTTP 409 status code string: a key reused for another alert. */
    private static final String STATUS_CONFLICT = "409";
    /** Description for HTTP 403 responses. */
    private static final String DESC_FORBIDDEN =
            "Forbidden - caller lacks the alerts permission, or does not teach the course";

    /** Service creating and listing manual alerts. */
    private final ManualAlertService manualAlertService;

    /**
     * Creates a manual alert and queues one notice per recipient.
     *
     * @param idempotencyKey client key; the same request again replays it
     * @param request course, title, message and recipients
     * @return 201 with the new alert, or 200 with the stored one on a replay
     */
    @Operation(summary = "Create a manual alert",
            description = "Stores the alert and queues one MANUAL_STUDENT_NOTICE_REQUESTED per student in the "
                    + "outbox, in one transaction. Students receive only the message; the title names the "
                    + "alert in the Backoffice list. Permission: backoffice.alerts.read (as notify); a caller without "
                    + "organization-wide report access must teach the course.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Alert created and notices queued",
                    content = @Content(schema = @Schema(implementation = ManualAlertResponseDto.class))),
            @ApiResponse(responseCode = "200", description = "Replay of an existing Idempotency-Key",
                    content = @Content(schema = @Schema(implementation = ManualAlertResponseDto.class))),
            @ApiResponse(responseCode = STATUS_BAD_REQUEST,
                    description = "Missing Idempotency-Key, invalid body, a student outside the course, "
                            + "or a course with no enrolled students",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = STATUS_FORBIDDEN, description = DESC_FORBIDDEN,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = STATUS_CONFLICT,
                    description = "The caller already used the Idempotency-Key for a different alert "
                            + "(another course, title, message or recipients)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @PostMapping
    @RequirePermission(value = BackofficePermissions.ALERTS_WRITE,
            legacyRoles = {LegacyRoles.ADMIN, LegacyRoles.PROFESSOR})
    @ResolveAuditActor
    public ResponseEntity<ManualAlertResponseDto> createManualAlert(
            @RequestHeader("Idempotency-Key") final String idempotencyKey,
            @Valid @RequestBody final ManualAlertRequestDto request) {
        final ManualAlertResponseDto created = manualAlertService.create(request, idempotencyKey);
        return ResponseEntity.status(created.isReplayed() ? HttpStatus.OK : HttpStatus.CREATED).body(created);
    }

    /**
     * Lists manual alerts newest first.
     *
     * @param courseId course to list; omitted, every course of the organization
     *                 (callers with organization-wide report access only)
     * @return the alerts
     */
    @Operation(summary = "List manual alerts",
            description = "Newest first and unpaginated. The administrative history is paged in GET "
                    + "/reports/alerts/manual/page (ADMIN, backoffice.alert-history.read). A caller "
                    + "without organization-wide report access must name a course they teach. "
                    + "Permission: backoffice.alerts.read.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Manual alerts",
                    content = @Content(array = @ArraySchema(
                            schema = @Schema(implementation = ManualAlertResponseDto.class)))),
            @ApiResponse(responseCode = STATUS_FORBIDDEN, description = DESC_FORBIDDEN,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @GetMapping
    @RequirePermission(value = BackofficePermissions.ALERTS_READ,
            legacyRoles = {LegacyRoles.ADMIN, LegacyRoles.PROFESSOR})
    public List<ManualAlertResponseDto> getManualAlerts(
            @RequestParam(value = "courseId", required = false) final String courseId) {
        return manualAlertService.list(courseId);
    }

    /**
     * Takes a manual alert out of the lists, keeping its record and its notices.
     *
     * @param id manual alert identifier
     */
    @Operation(summary = "Logically delete manual alert",
            description = "Takes the alert out of the lists and counters. The record, the notices "
                    + "already sent and the idempotency key stay. ADMIN only.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Manual alert logically deleted"),
            @ApiResponse(responseCode = STATUS_BAD_REQUEST, description = "Invalid manual alert UUID",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "Manual alert missing or already removed",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = STATUS_FORBIDDEN, description = "Caller lacks the ADMIN role",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @RequirePermission(value = BackofficePermissions.ALERT_MANAGEMENT_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    @ResolveAuditActor
    public void deleteManualAlert(@PathVariable final UUID id) {
        manualAlertService.delete(id);
    }
}
