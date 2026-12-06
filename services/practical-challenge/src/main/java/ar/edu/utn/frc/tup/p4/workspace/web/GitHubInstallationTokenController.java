package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.workspace.application.RepositoryReadTokenService;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github.GitHubInstallationTokenProvider;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.GitHubInstallationTokenRequest;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.GitHubInstallationTokenResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Hands a platform service a read-only GitHub App installation token for one
 * persisted repository. The repository is resolved from the database and from
 * the authorized configuration source (the cohort of an attempt, the institutional
 * Backoffice template, or a persisted regrade snapshot); an organization,
 * owner or cohort sent by the caller is never trusted. Only another
 * microservice may call it, and the token carries contents:read for a single
 * repository, so a compromised consumer can neither write nor reach another
 * repository with it. The token and the app private key never leave this
 * service.
 */
@RestController
@RequestMapping("${app.api.private-path}/workspace/github")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class GitHubInstallationTokenController {

    /** Authorizer and minter of the persisted-resource read token. */
    private final RepositoryReadTokenService readTokenService;

    /**
     * Mints a read-only token for one persisted, registered repository.
     * @param request the repository full name
     * @return the token and the instant it stops being usable
     */
    @Operation(summary = "Mint a read-only installation token for one persisted repository",
            description = "Resolves the exact persisted attempt, institutional template or regrade snapshot and mints a "
                    + "GitHub App installation token restricted to that one repository and contents:read. "
                    + "Requires the MS role and the practical-challenge.workspace.read-token scope. "
                    + "The token is never logged.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Token minted",
                    content = @Content(schema = @Schema(implementation = GitHubInstallationTokenResponse.class))),
            @ApiResponse(responseCode = "400", description = "Malformed repository full name",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "403", description = "Repository is not a registered resource",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "503", description = "Trusted configuration or provider credential unavailable",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    // Service-only gate: the MS role plus a dedicated scope granted to the Sandbox caller through the registry.
    // It must not reuse a person permission code (the registry refuses scopes that collide with one).
    @PreAuthorize("hasRole('MS') and hasAuthority('practical-challenge.workspace.read-token')")
    @PostMapping("/installation-tokens")
    public ResponseEntity<GitHubInstallationTokenResponse> installationToken(
            @Valid @RequestBody GitHubInstallationTokenRequest request) {
        GitHubInstallationTokenProvider.ScopedToken token = readTokenService.mint(request.repository());
        return ResponseEntity.ok(new GitHubInstallationTokenResponse(token.token(), token.expiresAt().toString()));
    }
}
