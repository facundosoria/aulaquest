package ar.edu.utn.frc.tup.p4.shared.events;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.time.Instant;
import java.util.UUID;

/**
 * Payload carried by {@link ChallengeEventTypes#ATTEMPT_EXPIRED} when an attempt
 * reaches its time limit and expires.
 *
 * @param attemptId attempt identifier
 * @param challengeId challenge identifier
 * @param userId student identifier
 * @param courseId course context identifier
 * @param contentType challenge content type (THEORETICAL or PRACTICAL)
 * @param expiredAt instant when the attempt expired
 * @param onTimeLimit effective time-limit action of the pinned version
 *     (SUBMIT, MARK_LATE or CLOSE), with the type-specific default applied
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"id_attempt", "challenge_id", "id_user", "id_course", "content_type", "expired_at", "on_time_limit"})
@SuppressWarnings("PMD.CommentSize")
public record AttemptExpiredPayload(
        @JsonProperty("id_attempt")
        UUID attemptId,
        @JsonProperty("challenge_id")
        UUID challengeId,
        @JsonProperty("id_user")
        UUID userId,
        @JsonProperty("id_course")
        UUID courseId,
        @JsonProperty("content_type")
        String contentType,
        @JsonProperty("expired_at")
        Instant expiredAt,
        @JsonProperty("on_time_limit")
        String onTimeLimit) {
}
