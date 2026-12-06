package ar.edu.utn.frc.tup.p4.shared.api.outbox;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Response representation for a failed outbox publication event (Tarea #1262).
 *
 * @param id outbox event unique identifier
 * @param aggregateId identifier of the producing aggregate
 * @param eventType type of domain event
 * @param status publication lifecycle status of the event
 * @param attemptCount number of publication attempts executed
 * @param lastError error description from the latest attempt
 * @param createdAt timestamp when the event was initially written
 * @param publishAt earliest publication time of the event, when it was scheduled
 * @param publishingStartedAt timestamp when a publisher claimed the event, for a PUBLISHING row
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Failed outbox event awaiting administrative action")
public record FailedEventResponse(
        @Schema(description = "Outbox event identifier")
        @JsonProperty("id")
        UUID id,

        @Schema(description = "Aggregate identifier")
        @JsonProperty("aggregate_id")
        UUID aggregateId,

        @Schema(description = "Domain event type")
        @JsonProperty("event_type")
        String eventType,

        @Schema(description = "Publication lifecycle status")
        @JsonProperty("status")
        String status,

        @Schema(description = "Number of publication attempts")
        @JsonProperty("attempt_count")
        Integer attemptCount,

        @Schema(description = "Last publication error details")
        @JsonProperty("last_error")
        String lastError,

        @Schema(description = "Creation timestamp")
        @JsonProperty("created_at")
        LocalDateTime createdAt,

        @Schema(description = "Earliest publication time, when the event was scheduled")
        @JsonProperty("publish_at")
        LocalDateTime publishAt,

        @Schema(description = "Timestamp when a publisher claimed the event")
        @JsonProperty("publishing_started_at")
        LocalDateTime publishingStartedAt
) {
}
