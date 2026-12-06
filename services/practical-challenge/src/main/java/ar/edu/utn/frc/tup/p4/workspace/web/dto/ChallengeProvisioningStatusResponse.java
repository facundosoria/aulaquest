package ar.edu.utn.frc.tup.p4.workspace.web.dto;

import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * Where the template repository of a challenge stands, as the professor editor
 * reads it while it is being created in the background.
 * @param challengeId the challenge id
 * @param status the provisioning status
 * @param retryable whether a manual retry may succeed, meaningful only on FAILED
 * @param errorCode the stable code of the failure, or null when there is none
 * @param baselineMatches whether the generated tree matches the snapshot the
 *        editor was seeded with; null until the challenge is READY
 * @param updatedAt the instant the provisioning state last changed
 */
@SuppressWarnings("PMD.CommentSize")
public record ChallengeProvisioningStatusResponse(
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("status") ProvisioningStatus status,
        @JsonProperty("retryable") boolean retryable,
        @JsonProperty("error_code") String errorCode,
        @JsonProperty("baseline_matches") Boolean baselineMatches,
        @JsonProperty("updated_at") Instant updatedAt) {
}
