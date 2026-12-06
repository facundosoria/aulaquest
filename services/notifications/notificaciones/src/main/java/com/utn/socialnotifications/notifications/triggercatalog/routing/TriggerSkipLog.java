package com.utn.socialnotifications.notifications.triggercatalog.routing;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * Structured log payload emitted when an event is skipped because its trigger is unknown or
 * inactive (G02-T13). It deliberately excludes the event payload to avoid exposing domain data.
 *
 * @param event fixed event name, {@code notification_event_skipped}.
 * @param reason stable skip reason.
 * @param eventId event identifier.
 * @param eventType event type identifier.
 * @param producer service that published the event.
 * @param timestamp instant when the skip was detected.
 */
@SuppressWarnings("PMD.CommentSize")
public record TriggerSkipLog(
        @JsonProperty("event") String event,
        @JsonProperty("reason") TriggerSkipReason reason,
        @JsonProperty("event_id") UUID eventId,
        @JsonProperty("event_type") String eventType,
        @JsonProperty("producer") String producer,
        @JsonProperty("timestamp") Instant timestamp) {
}
