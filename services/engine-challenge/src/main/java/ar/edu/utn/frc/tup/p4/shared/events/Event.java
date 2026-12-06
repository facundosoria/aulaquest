package ar.edu.utn.frc.tup.p4.shared.events;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.time.Instant;
import java.util.UUID;

/**
 * Immutable Kafka envelope for challenge domain events, following the shape
 * published to the consumer teams (see {@code docs/contracts/eventos-bus.md}).
 *
 * @param <T> payload type carried by the event
 * @param eventId unique event identifier, used by consumers to deduplicate
 * @param eventType logical event type constant
 * @param eventVersion payload contract version; the platform drops messages without it
 * @param timestamp instant when the event was produced
 * @param producer producing service name
 * @param organizationId organization of the row the event is about (additive, version 1)
 * @param payload typed domain payload
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"event_id", "event_type", "event_version", "timestamp", "producer", "organization_id",
        "payload"})
@SuppressWarnings("PMD.CommentSize")
public record Event<T>(
        @JsonProperty("event_id")
        UUID eventId,
        @JsonProperty("event_type")
        String eventType,
        @JsonProperty("event_version")
        int eventVersion,
        @JsonProperty("timestamp")
        Instant timestamp,
        @JsonProperty("producer")
        String producer,
        @JsonProperty("organization_id")
        UUID organizationId,
        @JsonProperty("payload")
        T payload) {

    /** Producer identity in the platform form {@code tema-XX-service-name} (contratos-kafka v8). */
    public static final String DEFAULT_PRODUCER = "tema-03-challenges-service";

    /** Only payload contract version accepted by the platform bus. */
    public static final int CURRENT_VERSION = 1;

    /**
     * Convenience constructor that assigns {@link #CURRENT_VERSION} and
     * {@link #DEFAULT_PRODUCER}.
     *
     * @param id unique event identifier
     * @param type logical event type constant
     * @param occurredAt instant when the event was produced
     * @param organization organization of the row the event is about
     * @param data typed domain payload
     */
    public Event(UUID id, String type, Instant occurredAt, UUID organization, T data) {
        this(id, type, CURRENT_VERSION, occurredAt, DEFAULT_PRODUCER, organization, data);
    }
}
