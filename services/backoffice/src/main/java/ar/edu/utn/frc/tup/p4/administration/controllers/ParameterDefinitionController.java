package ar.edu.utn.frc.tup.p4.administration.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterDefinitionRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterDefinitionResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.catalog.ParameterCatalogResponseDto;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterCatalogService;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterDefinitionService;
import ar.edu.utn.frc.tup.p4.administration.services.audit.ResolveAuditActor;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.LegacyRoles;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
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

/**
 * REST controller for managing the dynamic parameter definitions catalog (SL-02).
 */
@RestController
@RequestMapping({"${app.api.private-path:/api/backoffice}/parameters", "/api/administration/parameters"})
@RequiredArgsConstructor
@Tag(name = "Parameter Definitions", description = "Dynamic catalog and creation of parameter definitions")
public class ParameterDefinitionController {

    /**
     * Service handling parameter definitions catalog and validation.
     */
    private final ParameterDefinitionService parameterDefinitionService;

    /** Stores or describes parameterCatalogService. */
    private final ParameterCatalogService parameterCatalogService;

    /**
     * Registers a new parameter definition in the catalog.
     *
     * @param request creation request data
     * @param actorId user id from trusted gateway header
     * @return created parameter definition response
     */
    @Operation(summary = "Register dynamic parameter definition", description = "Only accessible by ADMIN.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Definition created successfully"),
            @ApiResponse(responseCode = "400", description = "Invalid payload or default value breaks validation rules"),
            @ApiResponse(responseCode = "403", description = "Forbidden: Insufficient permissions"),
            @ApiResponse(responseCode = "409", description = "Conflict: Parameter key already exists")
    })
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @RequirePermission(value = BackofficePermissions.PARAMETERS_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    @ResolveAuditActor
    public ParameterDefinitionResponseDto createDefinition(
            @Valid @RequestBody ParameterDefinitionRequestDto request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Id", required = false) String actorId) {
        return parameterDefinitionService.createDefinition(request, actorId);
    }

    /**
     * Retrieves all parameter definitions in the catalog.
     *
     * @return list of parameter definitions
     */
    @Operation(summary = "List all parameter definitions", description = "Accessible by ADMIN, PROFESSOR and authorized services.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Catalog list retrieved successfully"),
            @ApiResponse(responseCode = "403", description = "Forbidden: Insufficient permissions")
    })
    @GetMapping("/definitions")
    @PreAuthorize("@parameterReadAuthorization.allowed()")
    public List<ParameterDefinitionResponseDto> getAllDefinitions() {
        return parameterDefinitionService.getAllDefinitions();
    }

    /** Retrieves catalog capabilities and rejected declarations for an owner.
     *
     * @param owner microservice owner identifier
     * @return capabilities and rejected declarations
     */
    @GetMapping("/capabilities")
    @PreAuthorize("@parameterReadAuthorization.allowed()")
    public ParameterCatalogResponseDto getCapabilities(@RequestParam("owner") String owner) {
        return parameterCatalogService.findCapabilities(owner);
    }

    /**
     * Retrieves a parameter definition by key.
     *
     * @param key parameter key
     * @return parameter definition response
     */
    @Operation(summary = "Get parameter definition by key")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Definition retrieved successfully"),
            @ApiResponse(responseCode = "404", description = "Parameter definition not found"),
            @ApiResponse(responseCode = "403", description = "Forbidden: Insufficient permissions")
    })
    @GetMapping("/definitions/{key}")
    @PreAuthorize("@parameterReadAuthorization.allowed()")
    public ParameterDefinitionResponseDto getDefinitionByKey(@PathVariable("key") String key) {
        return parameterDefinitionService.getDefinitionByKey(key);
    }
}
