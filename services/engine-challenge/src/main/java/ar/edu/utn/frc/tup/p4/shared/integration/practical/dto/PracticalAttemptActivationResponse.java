package ar.edu.utn.frc.tup.p4.shared.integration.practical.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * Answer of the idempotent practical activation command.
 *
 * @param attemptId Motor attempt identity
 * @param status remote status, ACTIVATED on success
 * @param startedAt first applied academic start
 * @param activatedAt server instant the activation was applied
 * @param deadline first applied academic deadline, or null when unlimited
 * @param dataPlaneAllowed whether the solving data plane is enabled
 * @param alreadyActivated whether this answer replayed an existing activation
 * @param activationKey activation identity applied by the peer
 * @param desktopSessionId session the activation was bound to, or null
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record PracticalAttemptActivationResponse(
        @JsonProperty("attempt_id")
        UUID attemptId,

        @JsonProperty("status")
        String status,

        @JsonProperty("started_at")
        Instant startedAt,

        @JsonProperty("activated_at")
        Instant activatedAt,

        @JsonProperty("deadline")
        Instant deadline,

        @JsonProperty("data_plane_allowed")
        boolean dataPlaneAllowed,

        @JsonProperty("already_activated")
        boolean alreadyActivated,

        @JsonProperty("activation_key")
        UUID activationKey,

        @JsonProperty("desktop_session_id")
        String desktopSessionId) {
}
