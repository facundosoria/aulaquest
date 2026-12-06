package ar.edu.utn.frc.tup.p4.events;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.UUID;

// Common Kafka envelope shared by all platform events, with payload type T.
// It travels in snake_case (event_id, event_type, event_version);
// KafkaEventWire applies the naming. Unknown fields are ignored so a
// producer can add one without sending this service's listeners to the DLT.
// Line comments: a Javadoc would need seven @param tags, too long for PMD.
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
@SuppressWarnings("PMD.CommentSize")
public record EventEnvelope<T>(
        // Unique identifier of the event instance.
        UUID eventId,
        // Stable name that identifies what occurred.
        String eventType,
        // Version of the event contract.
        int eventVersion,
        // Instant when the event occurred, expressed in UTC.
        Instant timestamp,
        // Identifier of the microservice that produced the event.
        String producer,
        // Owning organization identifier (optional).
        @JsonInclude(JsonInclude.Include.NON_NULL)
        UUID organizationId,
        // Event-specific typed contract data.
        T payload) {

    /**
     * Backward-compatible constructor when organizationId is omitted.
     *
     * @param eventIdParam unique event identifier
     * @param eventTypeParam event type name
     * @param eventVersionParam contract version
     * @param timestampParam event occurrence instant
     * @param producerParam producing service identifier
     * @param payloadParam typed payload
     */
    public EventEnvelope(UUID eventIdParam, String eventTypeParam, int eventVersionParam,
                         Instant timestampParam, String producerParam, T payloadParam) {
        this(eventIdParam, eventTypeParam, eventVersionParam, timestampParam, producerParam, null, payloadParam);
    }

    /**
     * Returns a copy with its organization set by the producer.
     *
     * @param organization owning organization identifier
     * @return the same event stamped with the organization
     */
    public EventEnvelope<T> forOrganization(UUID organization) {
        return new EventEnvelope<>(eventId, eventType, eventVersion, timestamp,
                producer, organization, payload);
    }
}
