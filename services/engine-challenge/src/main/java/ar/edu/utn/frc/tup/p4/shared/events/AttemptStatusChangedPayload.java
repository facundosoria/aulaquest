package ar.edu.utn.frc.tup.p4.shared.events;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.time.Instant;
import java.util.UUID;

/**
 * Payload carried by {@link ChallengeEventTypes#ATTEMPT_STATUS_CHANGED} when an attempt
 * changes status or records a result without publishing a business event.
 *
 * @param attemptId attempt identifier
 * @param studentId student identifier
 * @param courseId course context identifier
 * @param challengeId challenge identifier
 * @param contentType challenge content type (THEORETICAL or PRACTICAL)
 * @param status current attempt status after the change
 * @param occurredAt instant when the status change was recorded
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"id_attempt", "id_user", "id_course", "challenge_id", "content_type", "status", "occurred_at"})
@SuppressWarnings("PMD.CommentSize")
public record AttemptStatusChangedPayload(
        @JsonProperty("id_attempt")
        UUID attemptId,
        @JsonProperty("id_user")
        UUID studentId,
        @JsonProperty("id_course")
        UUID courseId,
        @JsonProperty("challenge_id")
        UUID challengeId,
        @JsonProperty("content_type")
        String contentType,
        @JsonProperty("status")
        String status,
        @JsonProperty("occurred_at")
        Instant occurredAt) {
}
