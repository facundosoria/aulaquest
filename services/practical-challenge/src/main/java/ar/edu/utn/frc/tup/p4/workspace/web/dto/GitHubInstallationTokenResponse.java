package ar.edu.utn.frc.tup.p4.workspace.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Read-only GitHub App installation token of one repository.
 *
 * @param token the token value; it is never logged
 * @param expiresAt the instant the caller must stop using it
 */
public record GitHubInstallationTokenResponse(@JsonProperty("token") String token,
        @JsonProperty("expires_at") String expiresAt) {
}
