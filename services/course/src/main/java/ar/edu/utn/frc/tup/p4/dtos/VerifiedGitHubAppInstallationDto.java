package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Verified GitHub App installation returned by Practical Challenges. The JSON
 * names are explicit because this is a cross-service wire contract.
 *
 * @param installationId installation id confirmed for the configured App
 * @param organization canonical account login of the organization
 * @param targetType installation target type; only Organization is accepted
 */
public record VerifiedGitHubAppInstallationDto(
        @JsonProperty("installation_id") Long installationId,
        @JsonProperty("organization") String organization,
        @JsonProperty("target_type") String targetType) {
}
