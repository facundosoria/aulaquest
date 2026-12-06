package ar.edu.utn.frc.tup.p4.workspace.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * Pre-flight check of the Git workspace of a course, without any secret.
 * @param authorized whether the provider accepted the installation credentials
 * @param organization the organization the check resolved
 * @param installationId the installation id, or null when it could not be resolved
 * @param checkedAt the instant the check ran
 * @param detail a human readable description of the outcome
 */
public record GitStatusResponse(boolean authorized, String organization,
        @JsonProperty("installation_id") Long installationId,
        @JsonProperty("checked_at") Instant checkedAt, String detail) {
}
