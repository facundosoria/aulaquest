package ar.edu.utn.frc.tup.p4.reporting.dtos.events;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.UUID;

// The platform messaging contract fixes this type as a record with these six
// components. Checkstyle JavadocType requires one @param per component plus
// <T> (seven tags), which cannot fit PMD CommentSize's six-line limit, so that
// single rule is suppressed here and nowhere else.
/**
 * Generic envelope wrapping every event this service consumes.
 *
 * @param eventId unique event identifier, used for idempotency
 * @param eventType SCREAMING_SNAKE_CASE event name
 * @param eventVersion contract version; 0 when a legacy producer omits it
 * @param timestamp UTC instant the event was produced
 * @param producer logical name of the producing service
 * @param organizationId optional organization that owns the event
 * @param payload event-specific data
 * @param <T> payload type
 */
@SuppressWarnings("PMD.CommentSize")
@JsonIgnoreProperties(ignoreUnknown = true)
public record EventEnvelope<T>(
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
        T payload
) {

    /**
     * Compatibility constructor for envelopes published before organization context was added.
     *
     * @param legacyEventId unique event identifier
     * @param legacyEventType event name
     * @param legacyEventVersion contract version
     * @param legacyTimestamp event instant
     * @param legacyProducer logical producer name
     * @param legacyPayload event-specific payload
     */
    public EventEnvelope(UUID legacyEventId, String legacyEventType, int legacyEventVersion, Instant legacyTimestamp,
                         String legacyProducer, T legacyPayload) {
        this(legacyEventId, legacyEventType, legacyEventVersion, legacyTimestamp, legacyProducer, null, legacyPayload);
    }

    /**
     * Copies this envelope with the organization resolved from its body and Kafka headers.
     *
     * @param resolvedOrganizationId trusted organization identifier
     * @return a new envelope carrying the resolved organization
     */
    public EventEnvelope<T> withOrganizationId(UUID resolvedOrganizationId) {
        return new EventEnvelope<>(eventId, eventType, eventVersion, timestamp, producer,
                resolvedOrganizationId, payload);
    }
}
