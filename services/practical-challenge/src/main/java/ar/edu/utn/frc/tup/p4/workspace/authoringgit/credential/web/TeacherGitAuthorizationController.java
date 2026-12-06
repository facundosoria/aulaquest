package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.command.TeacherGitCloneCommandFactory;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.command.TeacherGitCloneCommandInput;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.IssuedTeacherGitBootstrap;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitAuthorizationMetadata;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCommandNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitExternalBaseUrl;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialProperties;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitAuthorizationResponse;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitBootstrapRequest;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitBootstrapResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Professor API of the local teacher Git credential: issuing the one-use
 * bootstrap and the command, listing device authorizations and revoking one.
 * The caller is always the gateway-authenticated principal and the challenge
 * owner is resolved server-side, never read from the body.
 */
@Tag(name = "Teacher local Git", description = "Device credentials to clone and push a challenge template from a PC")
@RestController
@RequestMapping("${app.api.private-path}/challenges/{challengeId}/git-local/authorizations")
@SuppressWarnings("PMD.CommentSize")
public class TeacherGitAuthorizationController {

    /** Path of the teacher Git clone endpoint served by the proxy, below the private prefix. */
    private static final String CLONE_SUFFIX = "/challenges/%s/git-local/repository.git";

    /** Path of the bootstrap exchange endpoint, below the private prefix. */
    private static final String EXCHANGE_SUFFIX = "/git-local/bootstrap/exchange";

    /** Public script route the short PowerShell command downloads. */
    private static final String POWER_SHELL_SCRIPT_SUFFIX = "/teacher-git/clone.ps1";

    /** Public script route the short Bash command downloads. */
    private static final String BASH_SCRIPT_SUFFIX = "/teacher-git/clone.sh";

    /** Credential use cases. */
    private final TeacherGitCredentialService service;

    /** Renders the command shown once to the professor; absent until the command module is integrated. */
    private final ObjectProvider<TeacherGitCloneCommandFactory> commandFactory;

    /** Module configuration, source of the canonical external origin. */
    private final TeacherGitCredentialProperties properties;

    /** Configured private API prefix. */
    private final String privatePath;

    /** Configured public API prefix used by the downloadable scripts. */
    private final String publicPath;

    /**
     * Creates the controller.
     * @param credentialService credential use cases
     * @param cloneCommandFactory renders the one-line command
     * @param credentialProperties module configuration
     * @param configuredPrivatePath configured private API prefix
     * @param configuredPublicPath configured public API prefix
     */
    public TeacherGitAuthorizationController(TeacherGitCredentialService credentialService,
            ObjectProvider<TeacherGitCloneCommandFactory> cloneCommandFactory,
            TeacherGitCredentialProperties credentialProperties,
            @Value("${app.api.private-path}") String configuredPrivatePath,
            @Value("${app.api.public-path}") String configuredPublicPath) {
        this.service = credentialService;
        this.commandFactory = cloneCommandFactory;
        this.properties = credentialProperties;
        this.privatePath = trimTrailingSlash(configuredPrivatePath);
        this.publicPath = trimTrailingSlash(configuredPublicPath);
    }

    /**
     * Issues a one-use bootstrap and the command that exchanges it and clones
     * the challenge template from the professor's PC. The canonical external
     * origin is validated before anything is persisted, so a missing or unsafe
     * configuration never leaves a dangling bootstrap.
     * @param challengeId the challenge id
     * @param request the device label
     * @param authentication the gateway-authenticated professor
     * @return the bootstrap, the canonical URLs and the command
     */
    @Operation(summary = "Issue a one-use bootstrap and the clone command",
            description = "Requires the PROFESSOR role and the creator of the challenge. The response carries the "
                    + "one-use bootstrap and the command, never a long-lived credential, and is not cached.")
    @RequirePerson
    @RequirePermission(value = "practical-challenge.git-authorization.write", legacyRoles = {"PROFESSOR"})
    @PostMapping
    public ResponseEntity<TeacherGitBootstrapResponse> create(@PathVariable String challengeId,
            @Valid @RequestBody TeacherGitBootstrapRequest request,
            @Parameter(hidden = true) Authentication authentication) {
        String baseUrl = TeacherGitExternalBaseUrl.require(properties.baseUrl());
        TeacherGitCloneCommandFactory factory = commandFactory.getIfAvailable();
        if (factory == null) {
            throw new TeacherGitCommandNotConfiguredException();
        }
        IssuedTeacherGitBootstrap issued = service.createBootstrap(challengeId, authentication.getName(), request);
        String cloneUrl = baseUrl + privatePath + CLONE_SUFFIX.formatted(challengeId);
        String exchangeUrl = baseUrl + privatePath + EXCHANGE_SUFFIX;
        TeacherGitCloneCommandInput input = new TeacherGitCloneCommandInput(issued.bootstrapCode(), exchangeUrl,
                cloneUrl, issued.repositorySlug(), issued.expiresAt());
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(new TeacherGitBootstrapResponse(issued.bootstrapCode(), cloneUrl, exchangeUrl,
                        issued.expiresAt(), factory.build(input), factory.buildBash(input),
                        factory.buildShort(input, baseUrl + publicPath + POWER_SHELL_SCRIPT_SUFFIX),
                        factory.buildShortBash(input, baseUrl + publicPath + BASH_SCRIPT_SUFFIX)));
    }

    /**
     * Lists the device authorizations of the challenge.
     * @param challengeId the challenge id
     * @param authentication the gateway-authenticated professor
     * @return the metadata, never a bearer or a hash
     */
    @Operation(summary = "List the device authorizations of a challenge",
            description = "Requires the PROFESSOR role and the creator of the challenge. Returns metadata only.")
    @RequirePerson
    @RequirePermission(value = "practical-challenge.git-authorization.read", legacyRoles = {"PROFESSOR"})
    @GetMapping
    public List<TeacherGitAuthorizationResponse> list(@PathVariable String challengeId,
            @Parameter(hidden = true) Authentication authentication) {
        return service.listAuthorizations(challengeId, authentication.getName()).stream()
                .map(TeacherGitAuthorizationController::toResponse)
                .toList();
    }

    /**
     * Revokes a device authorization immediately.
     * @param challengeId the challenge id
     * @param authorizationId the authorization id
     * @param authentication the gateway-authenticated professor
     */
    @Operation(summary = "Revoke a device authorization",
            description = "Requires the PROFESSOR role and the creator of the challenge. Revocation is immediate "
                    + "and idempotent; the secret cannot be recovered.")
    @RequirePerson
    @RequirePermission(value = "practical-challenge.git-authorization.write", legacyRoles = {"PROFESSOR"})
    @DeleteMapping("/{authorizationId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@PathVariable String challengeId, @PathVariable UUID authorizationId,
            @Parameter(hidden = true) Authentication authentication) {
        service.revoke(challengeId, authentication.getName(), authorizationId);
    }

    private static TeacherGitAuthorizationResponse toResponse(TeacherGitAuthorizationMetadata metadata) {
        return new TeacherGitAuthorizationResponse(metadata.authorizationId(), metadata.deviceLabel(),
                metadata.createdAt(), metadata.lastUsedAt(), metadata.expiresAt(), metadata.revokedAt());
    }

    private static String trimTrailingSlash(String path) {
        return path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
    }
}
