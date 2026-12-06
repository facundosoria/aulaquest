package ar.edu.utn.frc.tup.p4.administration.controllers;

import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.GitIntegrationResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.ResolvedGitIntegrationDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.StartInstallationRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.StartInstallationResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.UpdateGitIntegrationRequestDto;
import ar.edu.utn.frc.tup.p4.administration.services.GitIntegrationService;
import ar.edu.utn.frc.tup.p4.administration.services.audit.ResolveAuditActor;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.LegacyRoles;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Organization-scoped Git integration for the template repositories of Practicos.
 * Thin layer: the contract literals live here, the rules in the service. The
 * tenant of every person route comes only from the trusted Gateway context.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/backoffice}/git-integrations/organization-repository")
@RequiredArgsConstructor
@Tag(name = "Git integrations", description = "GitHub App integration per organization for Practicos templates")
public class GitIntegrationController {

    /** Use case port. */
    private final GitIntegrationService gitIntegrationService;

    /**
     * Starts the GitHub App installation of the active organization.
     * @param actorId administrator, injected by the Gateway
     * @param request optional return path of the frontend route
     * @return the authorization URL and its expiration
     */
    @Operation(summary = "Start the GitHub App installation of the organization",
            description = "Role: ADMIN. Returns the authorization URL with a single-use state. "
                    + "The optional body accepts only a relative return_path under the strict allowlist; "
                    + "the legacy organization is ignored and the tenant comes only from the Gateway context.")
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @RequirePermission(value = BackofficePermissions.GIT_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    @PostMapping("/installations")
    @ResponseStatus(HttpStatus.CREATED)
    public StartInstallationResponseDto startInstallation(
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Id", required = false) String actorId,
            @Parameter(hidden = true) @Valid @RequestBody(required = false) StartInstallationRequestDto request) {
        UUID organizationId = OrganizationContext.requireOrganizationId();
        String returnPath = request == null ? null : request.getReturnPath();
        return gitIntegrationService.startInstallation(organizationId, actorId, returnPath);
    }

    /**
     * Reads the administrative view of the organization integration.
     * @return the current configuration
     */
    @Operation(summary = "Read the organization Git integration",
            description = "Role: ADMIN. 404 if the organization never configured it or has no organization context.")
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @RequirePermission(value = BackofficePermissions.GIT_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    @GetMapping
    public GitIntegrationResponseDto find() {
        return gitIntegrationService.find(OrganizationContext.requireOrganizationId());
    }

    /**
     * Enables or disables the organization integration.
     * @param idempotencyKey key of the request, UUID recommended
     * @param actorId administrator, injected by the Gateway
     * @param request new value of the switch
     * @return the resulting configuration
     */
    @Operation(summary = "Enable or disable the organization Git integration",
            description = "Role: ADMIN. Only enabled can change. The same Idempotency-Key with another body "
                    + "inside the same organization is a 409; another organization never shares the key.")
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @RequirePermission(value = BackofficePermissions.GIT_WRITE, legacyRoles = {LegacyRoles.ADMIN})
    @ResolveAuditActor
    @PutMapping
    public GitIntegrationResponseDto update(
            @Parameter(description = "Idempotency key generated by the client (UUID v4 recommended)")
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Id", required = false) String actorId,
            @Valid @RequestBody UpdateGitIntegrationRequestDto request) {
        UUID organizationId = OrganizationContext.requireOrganizationId();
        return gitIntegrationService.updateEnabled(organizationId, request.getEnabled(), idempotencyKey, actorId);
    }

    /**
     * Resolves the integration of one organization for Practicos.
     * @param organizationId organization UUID, mandatory
     * @return provider, organization, API base URL, installation and organization ids
     */
    @Operation(summary = "Resolve the organization Git integration (M2M)",
            description = "Service MS with scope backoffice.git.organization-repository.read and audience "
                    + "backoffice-service. organization_id is mandatory and is the only tenant source; a header is "
                    + "never a tenant. 200 only if ACTIVE and enabled; 404 if not configured or foreign; 409 if not "
                    + "operable; 400 if organization_id is missing or malformed.")
    @PreAuthorize(SecurityExpressions.GIT_ORGANIZATION_REPOSITORY_READER)
    @GetMapping("/resolved")
    public ResolvedGitIntegrationDto resolve(
            @Parameter(description = "Organization UUID to resolve", required = true)
            @RequestParam("organization_id") UUID organizationId) {
        return gitIntegrationService.resolve(organizationId);
    }
}
