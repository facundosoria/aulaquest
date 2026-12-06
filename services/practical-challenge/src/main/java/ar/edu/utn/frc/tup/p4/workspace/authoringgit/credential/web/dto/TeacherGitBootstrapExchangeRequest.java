package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * Request that exchanges a one-use bootstrap for a device credential.
 *
 * @param bootstrapCode the clear one-use bootstrap
 * @param challengeId optional canonical challenge binding, required by the
 *        text/plain answer
 */
public record TeacherGitBootstrapExchangeRequest(
        @JsonProperty("bootstrap_code")
        @NotBlank
        String bootstrapCode,
        @JsonProperty("challenge_id")
        @Pattern(regexp = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}",
                message = "challenge_id must be a UUID")
        String challengeId) {

    /**
     * Redacts the show-once bootstrap so an accidental log never leaks it.
     * @return the safe textual form
     */
    @Override
    public String toString() {
        return "TeacherGitBootstrapExchangeRequest[bootstrapCode=REDACTED]";
    }
}
