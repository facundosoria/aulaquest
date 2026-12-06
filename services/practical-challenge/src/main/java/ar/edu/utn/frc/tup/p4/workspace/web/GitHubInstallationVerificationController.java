package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.GitHubInstallationVerificationException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.GitHubInstallationVerificationException.Reason;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github.GitHubInstallationTokenProvider;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github.VerifiedGitHubInstallation;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.GitHubInstallationVerificationProblem;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.GitHubInstallationVerificationResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;

import lombok.RequiredArgsConstructor;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.regex.Pattern;

/**
 * Verifies that a GitHub App installation id returned by an untrusted install
 * callback belongs to this service's App and is an organization installation.
 * The lookup uses the App credentials owned here, never the caller's claim,
 * and it neither mints an installation token nor persists the result.
 */
@RestController
@RequestMapping("${app.api.private-path}/internal/github/app-installations")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class GitHubInstallationVerificationController {

    /**
     * Strict ASCII decimal representation of an installation identifier.
     */
    private static final Pattern DECIMAL_DIGITS = Pattern.compile("[0-9]+");

    /**
     * Media type of the successful verification body.
     */
    private static final String JSON_MEDIA_TYPE = "application/json";

    /**
     * Media type of every problem body documented for this endpoint.
     */
    private static final String PROBLEM_MEDIA_TYPE = "application/problem+json";

    /**
     * Provider that owns the App credentials and performs the lookup.
     */
    private final GitHubInstallationTokenProvider tokenProvider;

    /**
     * Verifies one installation of this GitHub App.
     * @param installationId installation identifier from the path
     * @return the canonical installation id, organization login and target type
     */
    @Operation(summary = "Verify a GitHub App installation for Courses",
            description = "Looks up the installation with this service's GitHub App credentials and accepts it only "
                    + "when it belongs to this App and targets an organization. Requires the MS role and the "
                    + "practical-challenge.github.installation.verify scope. It never mints a token or persists data.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Installation verified",
                    content = @Content(mediaType = JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = GitHubInstallationVerificationResponse.class))),
            @ApiResponse(responseCode = "400", description = "Malformed installation id",
                    content = @Content(mediaType = PROBLEM_MEDIA_TYPE,
                            schema = @Schema(implementation = GitHubInstallationVerificationProblem.class))),
            @ApiResponse(responseCode = "401",
                    description = "Platform authentication failure from the gateway; not an installation result",
                    content = @Content(mediaType = PROBLEM_MEDIA_TYPE)),
            @ApiResponse(responseCode = "403",
                    description = "Platform authorization failure from the gateway; not an installation result",
                    content = @Content(mediaType = PROBLEM_MEDIA_TYPE)),
            @ApiResponse(responseCode = "404", description = "No installation of this App at that id",
                    content = @Content(mediaType = PROBLEM_MEDIA_TYPE,
                            schema = @Schema(implementation = GitHubInstallationVerificationProblem.class))),
            @ApiResponse(responseCode = "422", description = "The installation targets a user account",
                    content = @Content(mediaType = PROBLEM_MEDIA_TYPE,
                            schema = @Schema(implementation = GitHubInstallationVerificationProblem.class))),
            @ApiResponse(responseCode = "502", description = "Malformed or mismatched GitHub response",
                    content = @Content(mediaType = PROBLEM_MEDIA_TYPE,
                            schema = @Schema(implementation = GitHubInstallationVerificationProblem.class))),
            @ApiResponse(responseCode = "503",
                    description = "GitHub App authentication failed, GitHub is unavailable or rate limited; "
                            + "Retry-After accompanies a rate limit",
                    content = @Content(mediaType = PROBLEM_MEDIA_TYPE,
                            schema = @Schema(implementation = GitHubInstallationVerificationProblem.class)))
    })
    @PreAuthorize("hasRole('MS') and hasAuthority('practical-challenge.github.installation.verify')")
    @GetMapping("/{installation_id}")
    public ResponseEntity<GitHubInstallationVerificationResponse> verifyInstallation(
            @PathVariable("installation_id") String installationId) {
        VerifiedGitHubInstallation installation = tokenProvider.verifyInstallation(parseInstallationId(installationId));
        return ResponseEntity.ok(GitHubInstallationVerificationResponse.from(installation));
    }

    @SuppressWarnings("PMD.PreserveStackTrace")
    private static long parseInstallationId(String rawInstallationId) {
        if (rawInstallationId == null || !DECIMAL_DIGITS.matcher(rawInstallationId).matches()) {
            throw invalidInstallationId();
        }
        try {
            long installationId = Long.parseLong(rawInstallationId);
            if (installationId <= 0) {
                throw invalidInstallationId();
            }
            return installationId;
        } catch (NumberFormatException overflow) {
            throw invalidInstallationId();
        }
    }

    private static GitHubInstallationVerificationException invalidInstallationId() {
        return new GitHubInstallationVerificationException(Reason.INSTALLATION_ID_INVALID);
    }
}
