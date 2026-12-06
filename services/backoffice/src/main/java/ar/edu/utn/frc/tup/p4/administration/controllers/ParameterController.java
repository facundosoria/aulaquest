package ar.edu.utn.frc.tup.p4.administration.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterCatalogQueryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterHistoryResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.UpdateParameterRequestDto;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import ar.edu.utn.frc.tup.p4.administration.services.audit.ResolveAuditActor;
import ar.edu.utn.frc.tup.p4.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.common.dtos.PageDto;
import ar.edu.utn.frc.tup.p4.common.dtos.PageQueryDto;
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
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * REST controller for the global parameters registry (HU01).
 * Thin layer: validates the input and delegates to the use case port.
 * Contract: {@code docs/openapi/administration-parameters.yaml}.
 */
@RestController
@RequestMapping({"${app.api.private-path:/api/backoffice}/parameters", "/api/administration/parameters"})
@RequiredArgsConstructor
@Tag(name = "Parameters", description = "Current catalog and mutation of global parameters")
public class ParameterController {

    /** OpenAPI response code of a successful call. */
    private static final String HTTP_OK = "200";

    /** OpenAPI response code of an invalid page or size. */
    private static final String HTTP_BAD_REQUEST = "400";

    /** OpenAPI response code of a caller without the required role. */
    private static final String HTTP_FORBIDDEN = "403";

    /** OpenAPI response code of an unexpected failure. */
    private static final String HTTP_SERVER_ERROR = "500";

    /** OpenAPI description of an unexpected failure. */
    private static final String SERVER_ERROR_DESCRIPTION = "Internal Server Error";

    /** OpenAPI response code when parameter is not found in registry. */
    private static final String HTTP_NOT_FOUND = "404";

    /** OpenAPI response code of a removal without an organization override. */
    private static final String HTTP_CONFLICT = "409";

    /** OpenAPI description when parameter is not found in registry. */
    private static final String NOT_FOUND_DESCRIPTION = "Parameter does not exist in registry";

    /** OpenAPI description of parameter key parameter. */
    private static final String PARAM_KEY_DESCRIPTION = "Parameter identifier in registry (PAR-XX)";

    /** Example of parameter key parameter. */
    private static final String PARAM_KEY_EXAMPLE = "PAR-13";

    /** Read access of the catalog: people with a role or services with the read scope. */
    private static final String PARAMETER_READ = "@parameterReadAuthorization.allowed()";

    /** Description of forbidden access. */
    private static final String FORBIDDEN_DESCRIPTION = "Forbidden: insufficient permissions";

    /**
     * Use case port for the parameters registry.
     */
    private final GlobalParameterService parameterService;

    /**
     * Lists the whole current catalog as a bare array: the contract every
     * consumer reads today, kept while they migrate to the paginated one.
     * Hidden in the generated OpenAPI: springdoc folds both methods of the
     * path into one operation, documented by the paginated method and
     * {@code ParameterArrayOpenApiCustomizer}.
     * @return the current value and version of every listed parameter
     */
    @Operation(
            hidden = true,
            summary = "Active catalog of parameters (bare array)",
            description = "Without page and size, returns the whole catalog as a JSON array sorted by "
                    + "key ascending, as before the paginated contract. Sending page or size returns "
                    + "the paginated envelope instead. Same roles and exclusions as the paginated call.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = HTTP_OK, description = "Whole current catalog"),
            @ApiResponse(
                    responseCode = HTTP_FORBIDDEN,
                    description = FORBIDDEN_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = HTTP_SERVER_ERROR,
                    description = SERVER_ERROR_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(PARAMETER_READ)
    @GetMapping(params = {"!page", "!size"})
    public List<ParameterResponseDto> findAll() {
        return parameterService.findAll();
    }

    /**
     * Lists one page of the current catalog of parameters.
     * @param query page and size (the size defaults to 100), filters and order
     * @return the current value and version of the parameters of the page
     */
    @Operation(
            summary = "Active catalog of parameters",
            description = "With page or size, returns a page of the current value and version of each "
                    + "parameter, sorted by key ascending unless sort says otherwise. type, status and q "
                    + "filter the whole catalog before slicing, so total_elements counts only the matching "
                    + "parameters. The default size is 100; iterate pages while page is lower than "
                    + "total_pages - 1. Without page and size, returns the whole catalog as a bare array "
                    + "instead, ignoring the filters (deprecated, transitional until consumers migrate). "
                    + "Roles: ADMIN, PROFESSOR and services with MS + backoffice.parameters.read "
                    + "(legacy READ_PARAMS still accepted). "
                    + "Leaves out PAR-26, which system setting SYS-06 edits; it stays readable by key. "
                    + "Never exposes change author nor history.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = HTTP_OK,
                    description = "Whole catalog as an array (no page nor size) or one page of it"),
            @ApiResponse(
                    responseCode = HTTP_BAD_REQUEST,
                    description = "Invalid page, size, type, status, q or sort",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = HTTP_FORBIDDEN,
                    description = FORBIDDEN_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = HTTP_SERVER_ERROR,
                    description = SERVER_ERROR_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(PARAMETER_READ)
    @GetMapping
    public PageDto<ParameterResponseDto> findPage(@Valid @ParameterObject ParameterCatalogQueryDto query) {
        return parameterService.findAll(query);
    }

    /**
     * Gets the current value of one parameter.
     * @param key parameter identifier, e.g. "PAR-01"
     * @return the current value and version of the parameter
     */
    @Operation(
            summary = "Current value of a parameter",
            description = "Returns current value and version of the parameter. "
                    + "Roles: ADMIN, PROFESSOR and services with MS + backoffice.parameters.read "
                    + "(legacy READ_PARAMS still accepted). "
                    + "Never exposes change author nor history.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = HTTP_OK, description = "Current parameter value"),
            @ApiResponse(
                    responseCode = HTTP_FORBIDDEN,
                    description = FORBIDDEN_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = HTTP_NOT_FOUND,
                    description = NOT_FOUND_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = HTTP_SERVER_ERROR,
                    description = SERVER_ERROR_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(PARAMETER_READ)
    @GetMapping("/{key}")
    public ParameterResponseDto findByKey(
            @Parameter(description = PARAM_KEY_DESCRIPTION, example = PARAM_KEY_EXAMPLE)
            @PathVariable String key) {
        return parameterService.findByKey(key);
    }

    /**
     * Resolves an organization's override or the platform default for one key.
     *
     * @param key parameter identifier, e.g. "PAR-01"
     * @return the effective parameter for the organization
     */
    @Operation(summary = "Effective parameter value for an organization",
            description = "Requires X-Organization-Id. Resolves the organization override before the platform default.")
    @PreAuthorize(PARAMETER_READ)
    @GetMapping("/{key}/effective")
    public ParameterResponseDto findEffectiveByKey(@PathVariable String key) {
        return parameterService.findEffectiveByKey(key);
    }

    /**
     * Modifies a parameter, going forward and creating a new version.
     * @param key parameter identifier, e.g. "PAR-01"
     * @param idempotencyKey client generated key used to deduplicate retries
     * @param actorId identifier of the acting user, injected by the gateway
     * @param request new value and reason for the change
     * @return the resulting value and version
     */
    @Operation(
            summary = "Modify a parameter",
            description = "Creates a new version with the specified value; applies immediately going forward. "
                    + "Role: ADMIN only. Resending the same Idempotency-Key returns the previous result without "
                    + "creating another version.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = HTTP_OK,
                    description = "Parameter modified; returns resulting value and version"),
            @ApiResponse(
                    responseCode = "400",
                    description = "Missing Idempotency-Key, invalid body, or out-of-range value",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = HTTP_FORBIDDEN,
                    description = FORBIDDEN_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = HTTP_NOT_FOUND,
                    description = NOT_FOUND_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = HTTP_SERVER_ERROR,
                    description = SERVER_ERROR_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @RequirePermission(value = BackofficePermissions.PARAMETERS_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    @ResolveAuditActor
    @PutMapping("/{key}")
    public ParameterResponseDto update(
            @Parameter(description = PARAM_KEY_DESCRIPTION, example = PARAM_KEY_EXAMPLE)
            @PathVariable String key,
            @Parameter(description = "Idempotency key generated by client (UUID v4 recommended)")
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            // Optional on purpose: arguments resolve before @PreAuthorize, so a
            // required header answered 400 to a service token instead of 403.
            // Every user principal carries it: the Gateway filter requires it.
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Id", required = false) String actorId,
            @Valid @RequestBody UpdateParameterRequestDto request) {
        return parameterService.update(key, request, idempotencyKey, actorId);
    }

    /**
     * Gets the whole historical audit log of a parameter as a bare array,
     * the contract the front end reads today. Hidden in the generated
     * OpenAPI, like {@link #findAll()}.
     * @param key parameter identifier, e.g. PARAM_KEY_EXAMPLE
     * @return every version and change reason, from newest to oldest
     */
    @Operation(
            hidden = true,
            summary = "Version history of a parameter (bare array)",
            description = "Without page and size, returns the whole history as a JSON array from newest to "
                    + "oldest, as before the paginated contract. Sending page or size returns the "
                    + "paginated envelope instead. Role: ADMIN only.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = HTTP_OK, description = "Whole version history, newest first"),
            @ApiResponse(
                    responseCode = HTTP_FORBIDDEN,
                    description = "Forbidden: requires ADMIN role",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = HTTP_NOT_FOUND,
                    description = NOT_FOUND_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = HTTP_SERVER_ERROR,
                    description = SERVER_ERROR_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @RequirePermission(value = BackofficePermissions.PARAMETERS_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    @GetMapping(value = "/{key}/history", params = {"!page", "!size"})
    public List<ParameterHistoryResponseDto> findHistoryByKey(
            @Parameter(description = PARAM_KEY_DESCRIPTION, example = PARAM_KEY_EXAMPLE)
            @PathVariable String key) {
        return parameterService.findHistoryByKey(key);
    }

    /**
     * Gets one page of the historical audit log of a parameter.
     * @param key parameter identifier, e.g. PARAM_KEY_EXAMPLE
     * @param query page and size of the history page
     * @return page of versions and change reasons, from newest to oldest
     */
    @Operation(
            summary = "Version history of a parameter",
            description = "With page or size, returns a page of the immutable change history with previous "
                    + "values, reason and author, from newest to oldest. The default size is 10; iterate "
                    + "pages while page is lower than total_pages - 1. Without page and size, returns the "
                    + "whole history as a bare array instead (deprecated, transitional until consumers "
                    + "migrate). Role: ADMIN only.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = HTTP_OK,
                    description = "Whole history as an array (no page nor size) or one page of it, newest first"),
            @ApiResponse(
                    responseCode = HTTP_BAD_REQUEST,
                    description = "Invalid page or size",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = HTTP_FORBIDDEN,
                    description = "Forbidden: requires ADMIN role",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = HTTP_NOT_FOUND,
                    description = NOT_FOUND_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = HTTP_SERVER_ERROR,
                    description = SERVER_ERROR_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @RequirePermission(value = BackofficePermissions.PARAMETERS_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    @GetMapping("/{key}/history")
    public PageDto<ParameterHistoryResponseDto> findHistoryPage(
            @Parameter(description = PARAM_KEY_DESCRIPTION, example = PARAM_KEY_EXAMPLE)
            @PathVariable String key,
            @Valid @ParameterObject PageQueryDto query) {
        return parameterService.findHistoryByKey(key, query);
    }

    /**
     * Removes the organization's override, or deprecates a definition the
     * organization owns.
     * @param key parameter identifier, e.g. "PAR-01"
     * @param actorId identifier of the acting user, injected by the gateway
     * @return the parameter as the organization sees it after the removal
     */
    @Operation(
            summary = "Remove an organization override or deprecate an organization definition",
            description = "Removes the organization's override (the platform default applies again) or "
                    + "deprecates an organization-owned definition. Shared definitions are never deprecated "
                    + "from an organization: a platform key answers 403 and a key without override 409. "
                    + "Role: ADMIN only.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = HTTP_OK, description = "Override removed or organization definition deprecated"),
            @ApiResponse(
                    responseCode = HTTP_CONFLICT,
                    description = "The organization has no override of this key to remove",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = HTTP_FORBIDDEN,
                    description = FORBIDDEN_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = HTTP_NOT_FOUND,
                    description = NOT_FOUND_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = HTTP_SERVER_ERROR,
                    description = SERVER_ERROR_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @RequirePermission(value = BackofficePermissions.PARAMETERS_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    @ResolveAuditActor
    @DeleteMapping("/{key}")
    public ParameterResponseDto deleteByKey(
            @Parameter(description = PARAM_KEY_DESCRIPTION, example = PARAM_KEY_EXAMPLE)
            @PathVariable String key,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Id", required = false) String actorId) {
        return parameterService.deleteByKey(key, actorId);
    }
}
