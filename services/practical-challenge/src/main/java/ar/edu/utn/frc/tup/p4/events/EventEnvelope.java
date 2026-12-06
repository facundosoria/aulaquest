package ar.edu.utn.frc.tup.p4.events;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.UUID;

/**
 * Envelope every event of the platform bus travels in. Mirrors the shared
 * bus contract owned by the notifications team (Tema 11,
 * {@code contratos-kafka} version 13): six base fields plus the owning
 * organization, required for tenant events and null only for global events.
 *
 * <p>The wire is {@code snake_case} and has no camelCase alias:
 * {@code event_id}, {@code event_type}, {@code event_version},
 * {@code timestamp}, {@code producer}, {@code payload} and {@code organization_id}. The names are
 * declared explicitly instead of through a global naming strategy, which would
 * also rename the HTTP bodies of this service.
 * @param eventId unique id of the event ({@code event_id})
 * @param eventType what happened, distinguishes the events of a topic ({@code event_type}, a
 *        {@code SCREAMING_SNAKE_CASE} value that does not change)
 * @param eventVersion version of this event type's payload shape, starting at 1 ({@code event_version})
 * @param timestamp when the fact happened (ISO-8601, UTC)
 * @param producer name of the service that emitted the event
 * @param payload data of the fact
 * @param organizationId persisted owner, null only for explicit global event types
 * @param <T> the payload of the event
 */
@SuppressWarnings("PMD.CommentSize")
public record EventEnvelope<T>(
        @JsonProperty("event_id") UUID eventId,
        @JsonProperty("event_type") String eventType,
        @JsonProperty("event_version") int eventVersion,
        @JsonProperty("timestamp") Instant timestamp,
        @JsonProperty("producer") String producer,
        @JsonProperty("payload") T payload,
        @JsonProperty("organization_id") UUID organizationId
) {
    /**
     * Retains source compatibility for legacy sandbox inputs. Outgoing tenant
     * publishers must use the full constructor with the persisted organization.
     * @param id event identity
     * @param type event type
     * @param version payload version
     * @param occurredAt occurrence instant
     * @param source producer identity
     * @param fact typed fact
     */
    public EventEnvelope(UUID id, String type, int version, Instant occurredAt, String source, T fact) {
        this(id, type, version, occurredAt, source, fact, null);
    }
}
