package ar.edu.utn.frc.tup.p4.workspace.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotBlank;

/**
 * Request of a read-only GitHub App installation token for one repository.
 *
 * @param repository the repository full name, {@code owner/name}
 */
public record GitHubInstallationTokenRequest(@NotBlank @JsonProperty("repository") String repository) {
}
