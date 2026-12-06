package ar.edu.utn.frc.tup.p4.workspace.web.dto;

import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github.VerifiedGitHubInstallation;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Verified GitHub App installation of one organization, as trusted by this
 * service. It carries no token, credential or extra account data.
 *
 * @param installationId canonical installation identifier
 * @param organization canonical account login that owns the installation
 * @param targetType GitHub target type, always {@code Organization}
 */
public record GitHubInstallationVerificationResponse(
        @JsonProperty("installation_id") long installationId,
        @JsonProperty("organization") String organization,
        @JsonProperty("target_type") String targetType) {

    /**
     * Copies the canonical provider record into the wire response.
     * @param installation verified installation returned by the provider
     * @return the response with the three public fields
     */
    public static GitHubInstallationVerificationResponse from(VerifiedGitHubInstallation installation) {
        return new GitHubInstallationVerificationResponse(installation.installationId(),
                installation.organization(), installation.targetType());
    }
}
