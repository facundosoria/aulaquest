package ar.edu.utn.frc.tup.p4.administration.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.administration.dtos.settings.SystemSettingResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.settings.UpdateSystemSettingRequestDto;
import ar.edu.utn.frc.tup.p4.administration.services.SystemSettingService;
import ar.edu.utn.frc.tup.p4.administration.services.audit.ResolveAuditActor;
import ar.edu.utn.frc.tup.p4.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.LegacyRoles;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * REST controller of the system settings SYS-01..07 (HU19, S3-10).
 * Thin layer: validates the input and delegates to the use case port.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/backoffice}/system-settings")
@RequiredArgsConstructor
@Tag(name = "System settings", description = "Language, time zone, formats and report limits of the platform")
public class SystemSettingController {

    /** Any signed-in user or service: the front reads the settings on start. */
    static final String SETTINGS_READERS = "isAuthenticated()";

    /** OpenAPI response code of a successful call. */
    private static final String HTTP_OK = "200";

    /** OpenAPI response code of a caller without the required role. */
    private static final String HTTP_FORBIDDEN = "403";

    /** OpenAPI response code of an unexpected failure. */
    private static final String HTTP_SERVER_ERROR = "500";

    /** OpenAPI description of an unexpected failure. */
    private static final String SERVER_ERROR_DESCRIPTION = "Internal Server Error";

    /** Use case port of the system settings. */
    private final SystemSettingService systemSettingService;

    /**
     * Lists the system settings.
     * @return the current value and version of every setting, in key order
     */
    @Operation(
            summary = "System settings",
            description = "Returns SYS-01..08 with their current value and version. Any authenticated caller.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = HTTP_OK, description = "Current settings"),
            @ApiResponse(
                    responseCode = HTTP_SERVER_ERROR,
                    description = SERVER_ERROR_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SETTINGS_READERS)
    @GetMapping
    public List<SystemSettingResponseDto> findAll() {
        return systemSettingService.findAll();
    }

    /**
     * Saves a new value for one setting.
     * @param key setting key, e.g. "SYS-03"
     * @param actorId identifier of the acting user, injected by the gateway
     * @param request new value
     * @return the setting with its new version
     */
    @Operation(
            summary = "Modify a system setting",
            description = "Saves the value after checking the rule of its key and audits the change. "
                    + "Saving the current value again creates no version. Role: ADMIN only.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = HTTP_OK, description = "Setting saved; returns its value and version"),
            @ApiResponse(
                    responseCode = "400",
                    description = "Missing value or X-User-Id header, or a value that breaks the rule of its key",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = HTTP_FORBIDDEN,
                    description = "Forbidden: requires ADMIN role",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "404",
                    description = "The setting does not exist",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "409",
                    description = "Another admin saved the setting at the same time; reload and retry",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = HTTP_SERVER_ERROR,
                    description = SERVER_ERROR_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @RequirePermission(value = BackofficePermissions.SETTINGS_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    @ResolveAuditActor
    @PutMapping("/{key}")
    public SystemSettingResponseDto update(
            @Parameter(description = "Setting key (SYS-XX)", example = "SYS-03")
            @PathVariable("key") String key,
            // Optional on purpose, as in ParameterController: arguments resolve before
            // @PreAuthorize, so a required header answered 400 instead of 403.
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Id", required = false) String actorId,
            @Valid @RequestBody UpdateSystemSettingRequestDto request) {
        return systemSettingService.update(key, request.getValue(), actorId);
    }
}
