package ar.edu.utn.frc.tup.p4.workspace.web.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Dedicated {@code application/problem+json} body of the GitHub App
 * installation verification endpoint. It carries the exact lowercase wire
 * codes agreed with Courses and keeps the global {@code ErrorApi} uppercase
 * enum untouched.
 *
 * @param type the problem type URI, built from the lowercase wire code
 * @param title the short reason phrase of the HTTP status
 * @param status the HTTP status
 * @param detail the safe fixed English detail of the frozen reason
 * @param instance the URI of the failed request, omitted when unknown
 * @param code the exact lowercase wire code of this endpoint
 * @param retryAfterSeconds the provider delay in seconds when it sent one, otherwise null
 */
@Schema(name = "GitHubInstallationVerificationProblem",
        description = "Problem detail of the GitHub App installation verification endpoint.")
@SuppressWarnings("PMD.CommentSize")
public record GitHubInstallationVerificationProblem(
        @JsonProperty("type") String type,
        @JsonProperty("title") String title,
        @JsonProperty("status") int status,
        @JsonProperty("detail") String detail,
        @JsonProperty("instance") @JsonInclude(JsonInclude.Include.NON_NULL) String instance,
        @JsonProperty("code") @Schema(description = "Exact lowercase wire code of this endpoint",
                allowableValues = {"installation_id_invalid", "installation_not_found_for_app",
                        "installation_target_not_organization", "github_installation_response_invalid",
                        "github_app_authentication_failed", "github_rate_limited", "github_unavailable"})
                String code,
        @JsonProperty("retry_after_seconds") @JsonInclude(JsonInclude.Include.NON_NULL)
                Long retryAfterSeconds) {
}
