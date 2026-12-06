package ar.edu.utn.frc.tup.p4.reporting.controllers;

import ar.edu.utn.frc.tup.p4.administration.services.audit.ResolveAuditActor;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.LegacyRoles;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertThresholdRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertThresholdResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.services.AlertThresholdService;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Manages configurable alert thresholds (HU14, Task #326).
 * Access is limited to organization administrators.
 */
@RestController
@RequestMapping({"${app.api.private-path:/api/backoffice}/reports/alert-thresholds", "/api/reports/alert-thresholds"})
@RequiredArgsConstructor
@Tag(name = "Alert Thresholds", description = "CRUD management of organization-scoped alert thresholds (ADMIN only)")
public class AlertThresholdController {

    /** HTTP 200 status code string. */
    private static final String STATUS_OK = "200";
    /** HTTP 201 status code string. */
    private static final String STATUS_CREATED = "201";
    /** HTTP 204 status code string. */
    private static final String STATUS_NO_CONTENT = "204";
    /** HTTP 400 status code string. */
    private static final String STATUS_BAD_REQUEST = "400";
    /** HTTP 403 status code string. */
    private static final String STATUS_FORBIDDEN = "403";
    /** HTTP 404 status code string. */
    private static final String STATUS_NOT_FOUND = "404";
    /** Description for HTTP 403 response. */
    private static final String DESC_FORBIDDEN = "Forbidden - caller lacks ADMIN role";
    /** Description for HTTP 404 response. */
    private static final String DESC_NOT_FOUND = "Not Found - threshold does not exist";

    /** Service handling threshold management. */
    private final AlertThresholdService alertThresholdService;

    /**
     * Creates a new configurable alert threshold.
     *
     * @param request threshold payload
     * @return created threshold response
     */
    @Operation(summary = "Create alert threshold",
            description = "Creates a new alert threshold. Role: ADMIN only.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = STATUS_CREATED, description = "Threshold successfully created",
                    content = @Content(schema = @Schema(implementation = AlertThresholdResponseDto.class))),
            @ApiResponse(responseCode = STATUS_BAD_REQUEST, description = "Bad Request - invalid range or payload",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = STATUS_FORBIDDEN, description = DESC_FORBIDDEN,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @PostMapping
    @RequirePermission(value = BackofficePermissions.ALERT_MANAGEMENT_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    @ResolveAuditActor
    public ResponseEntity<AlertThresholdResponseDto> createThreshold(
            @Valid @RequestBody final AlertThresholdRequestDto request) {
        final AlertThresholdResponseDto response = alertThresholdService.createThreshold(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * Lists alert thresholds, optionally filtered by course identifier.
     *
     * @param courseId optional course filter
     * @return list of thresholds
     */
    @Operation(summary = "List alert thresholds",
            description = "Lists thresholds. Role: ADMIN only.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = STATUS_OK, description = "Thresholds list",
                    content = @Content(array = @ArraySchema(
                            schema = @Schema(implementation = AlertThresholdResponseDto.class)))),
            @ApiResponse(responseCode = STATUS_FORBIDDEN, description = DESC_FORBIDDEN,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @GetMapping
    @RequirePermission(value = BackofficePermissions.ALERT_MANAGEMENT_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    public List<AlertThresholdResponseDto> getThresholds(
            @RequestParam(value = "courseId", required = false) final String courseId) {
        return alertThresholdService.getThresholds(courseId);
    }

    /**
     * Retrieves an alert threshold by ID.
     *
     * @param id threshold identifier
     * @return threshold response
     */
    @Operation(summary = "Get alert threshold by ID",
            description = "Retrieves threshold details. Role: ADMIN only.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = STATUS_OK, description = "Threshold details",
                    content = @Content(schema = @Schema(implementation = AlertThresholdResponseDto.class))),
            @ApiResponse(responseCode = STATUS_NOT_FOUND, description = DESC_NOT_FOUND,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = STATUS_FORBIDDEN, description = DESC_FORBIDDEN,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @GetMapping("/{id}")
    @RequirePermission(value = BackofficePermissions.ALERT_MANAGEMENT_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    public AlertThresholdResponseDto getThresholdById(@PathVariable final UUID id) {
        return alertThresholdService.getThresholdById(id);
    }

    /**
     * Updates an existing alert threshold.
     *
     * @param id threshold identifier
     * @param request updated threshold payload
     * @return updated threshold response
     */
    @Operation(summary = "Update alert threshold",
            description = "Updates an alert threshold. An absent duration_minutes keeps the current "
                    + "duration and an explicit null clears it. An absent enabled keeps the current "
                    + "state and an explicit boolean value applies it. Role: ADMIN only.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = STATUS_OK, description = "Threshold successfully updated",
                    content = @Content(schema = @Schema(implementation = AlertThresholdResponseDto.class))),
            @ApiResponse(responseCode = STATUS_BAD_REQUEST, description = "Bad Request - invalid range or payload",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = STATUS_NOT_FOUND, description = DESC_NOT_FOUND,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = STATUS_FORBIDDEN, description = DESC_FORBIDDEN,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @PutMapping("/{id}")
    @RequirePermission(value = BackofficePermissions.ALERT_MANAGEMENT_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    @ResolveAuditActor
    public AlertThresholdResponseDto updateThreshold(
            @PathVariable final UUID id,
            @Valid @RequestBody final AlertThresholdRequestDto request) {
        return alertThresholdService.updateThreshold(id, request);
    }

    /**
     * Deletes an alert threshold by ID.
     *
     * @param id threshold identifier
     * @return no content status
     */
    @Operation(summary = "Delete alert threshold",
            description = "Deletes an alert threshold. Role: ADMIN only.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = STATUS_NO_CONTENT, description = "Threshold successfully deleted"),
            @ApiResponse(responseCode = STATUS_NOT_FOUND, description = DESC_NOT_FOUND,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = STATUS_FORBIDDEN, description = DESC_FORBIDDEN,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @DeleteMapping("/{id}")
    @RequirePermission(value = BackofficePermissions.ALERT_MANAGEMENT_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    @ResolveAuditActor
    public ResponseEntity<Void> deleteThreshold(@PathVariable final UUID id) {
        alertThresholdService.deleteThreshold(id);
        return ResponseEntity.noContent().build();
    }
}
