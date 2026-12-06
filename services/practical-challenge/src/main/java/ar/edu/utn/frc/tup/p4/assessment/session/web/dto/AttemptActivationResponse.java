package ar.edu.utn.frc.tup.p4.assessment.session.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

/**
 * The activation Practical applied, returned on the first call and on an
 * idempotent replay of the same activation identity.
 *
 * @param attemptId the attempt
 * @param status ACTIVATED when the row is active
 * @param activationKey the applied identity
 * @param startedAt the first applied academic start
 * @param activatedAt server instant the activation was applied
 * @param deadline the first applied academic deadline, null when unlimited
 * @param alreadyActivated true when this call replayed an earlier activation
 * @param dataPlaneAllowed true once the activation committed
 * @param desktopSessionId the session that proved the connected desktop, may be null
 */
@Schema(description = "Activation applied to a practical attempt")
@SuppressWarnings("PMD.CommentSize")
public record AttemptActivationResponse(@JsonProperty("attempt_id") String attemptId,
        @JsonProperty("status") String status,
        @JsonProperty("activation_key") String activationKey,
        @JsonProperty("started_at") Instant startedAt,
        @JsonProperty("activated_at") Instant activatedAt,
        @JsonProperty("deadline") Instant deadline,
        @JsonProperty("already_activated") boolean alreadyActivated,
        @JsonProperty("data_plane_allowed") boolean dataPlaneAllowed,
        @JsonProperty("desktop_session_id") String desktopSessionId) {

    /** Status reported by every successful activation. */
    public static final String ACTIVATED = "ACTIVATED";
}
