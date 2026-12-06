package ar.edu.utn.frc.tup.p4.dtos.events;

import ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException;
import ar.edu.utn.frc.tup.p4.exceptions.MissingOrganizationEventException;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Universal Kafka event envelope adhering to the
 * platform event specification.
 *
 * @param <T> type of the domain event payload
 * @param eventId unique identifier of the event instance
 * @param eventType domain event name in UPPERCASE_SNAKE_CASE
 * @param eventVersion schema contract version
 * @param timestamp instant when the event occurred in UTC
 * @param producer identifier of the producing microservice
 * @param organizationId organization the event belongs to, {@code
 *     organization_id} on the wire; null only for a global event
 * @param payload typed domain payload
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"event_id", "event_type", "event_version", "timestamp", "producer", "organization_id",
        "payload"})
public record EventEnvelope<T>(
        @JsonProperty("event_id")
        UUID eventId,
        @JsonProperty("event_type")
        String eventType,
        @JsonProperty("event_version")
        int eventVersion,
        @JsonProperty("timestamp")
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant timestamp,
        @JsonProperty("producer")
        String producer,
        @JsonProperty("organization_id")
        UUID organizationId,
        @JsonProperty("payload")
        T payload
) {

    /**
     * Minimum allowable schema contract version.
     */
    private static final int MIN_EVENT_VERSION = 1;

    /**
     * Default schema contract version applied when not explicitly provided.
     */
    private static final int DEFAULT_EVENT_VERSION = 1;

    /**
     * Compact canonical constructor validating required header attributes.
     * Ensures fail-fast semantics upon direct instantiation or Jackson deserialization
     * of malformed events.
     *
     * @throws NullPointerException if eventId or timestamp is null
     * @throws IllegalArgumentException if eventType or producer is null or blank,
     *                                  or if eventVersion is less than 1
     */
    public EventEnvelope {
        Objects.requireNonNull(eventId, "eventId must not be null");
        if (eventType == null || eventType.isBlank()) {
            throw new IllegalArgumentException("eventType must not be null or blank");
        }
        if (eventVersion < MIN_EVENT_VERSION) {
            throw new IllegalArgumentException("eventVersion must be positive (>= 1)");
        }
        Objects.requireNonNull(timestamp, "timestamp must not be null");
        if (producer == null || producer.isBlank()) {
            throw new IllegalArgumentException("producer must not be null or blank");
        }
    }

    /**
     * Returns the required organization for a tenant event.
     *
     * @return event organization
     * @throws MissingOrganizationEventException when the envelope has no organization
     */
    public UUID requireOrganizationId() {
        if (organizationId == null) {
            throw new MissingOrganizationEventException(
                    "Event has no organization_id: eventId=" + eventId + ", eventType=" + eventType);
        }
        return organizationId;
    }

    /**
     * Returns the event organization after checking it matches a row it names.
     *
     * @param rowOrganizationId organization of the named row
     * @return event organization
     * @throws MissingOrganizationEventException when the envelope has no organization
     * @throws MalformedEventException when the event and row organizations differ
     */
    public UUID requireOrganizationId(UUID rowOrganizationId) {
        UUID requiredOrganizationId = requireOrganizationId();
        if (rowOrganizationId == null || !requiredOrganizationId.equals(rowOrganizationId)) {
            throw new MalformedEventException("Event organization does not match the local row: eventId="
                    + eventId + ", eventType=" + eventType);
        }
        return requiredOrganizationId;
    }

    /**
     * Returns the event organization after checking it matches all local rows it
     * names. An empty row collection is valid; the envelope remains the source of
     * organization scope.
     *
     * @param rowOrganizationIds organizations of the named rows
     * @return event organization
     * @throws MissingOrganizationEventException when the envelope has no organization
     * @throws MalformedEventException when any row organization differs from the event
     */
    public UUID requireOrganizationId(Collection<UUID> rowOrganizationIds) {
        UUID requiredOrganizationId = requireOrganizationId();
        Set<UUID> rowOrganizations = new HashSet<>(rowOrganizationIds);
        if (rowOrganizations.contains(null)
                || (!rowOrganizations.isEmpty() && !rowOrganizations.equals(Set.of(requiredOrganizationId)))) {
            throw new MalformedEventException("Event organization does not match the local rows: eventId="
                    + eventId + ", eventType=" + eventType);
        }
        return requiredOrganizationId;
    }

    /**
     * Builds an envelope without an organization for a global event. Tenant event
     * consumers reject this envelope, and the outbox stamps the owner organization
     * of a tenant row when it writes one.
     *
     * @param id unique identifier of the event instance
     * @param type domain event name in UPPERCASE_SNAKE_CASE
     * @param version schema contract version
     * @param occurredAt instant when the event occurred in UTC
     * @param source identifier of the producing microservice
     * @param body typed domain payload
     */
    public EventEnvelope(UUID id, String type, int version, Instant occurredAt, String source, T body) {
        this(id, type, version, occurredAt, source, null, body);
    }

    /**
     * Returns a copy of this envelope that belongs to the given organization.
     *
     * @param organization organization the event belongs to
     * @return the same envelope with {@code organizationId} set
     * @throws NullPointerException when {@code organization} is null
     * @throws IllegalStateException when the envelope already belongs to
     *     another organization
     */
    public EventEnvelope<T> withOrganization(UUID organization) {
        Objects.requireNonNull(organization, "organization must not be null");
        if (organizationId != null && !organizationId.equals(organization)) {
            throw new IllegalStateException("envelope " + eventId + " already belongs to another organization");
        }
        return new EventEnvelope<>(eventId, eventType, eventVersion, timestamp, producer, organization, payload);
    }

    /**
     * Factory method to create a new EventEnvelope with
     * auto-generated UUID, current UTC timestamp, and explicit schema version.
     *
     * @param <T> type of the payload
     * @param eventType domain event name in UPPERCASE_SNAKE_CASE
     * @param eventVersion schema contract version
     * @param producer producing service name
     * @param payload typed event payload
     * @return fully populated EventEnvelope instance
     */
    public static <T> EventEnvelope<T> of(String eventType, int eventVersion,
                                          String producer, T payload) {
        return new EventEnvelope<>(UUID.randomUUID(), eventType, eventVersion,
                Instant.now(), producer, payload);
    }

    /**
     * Factory method to create a new EventEnvelope with
     * auto-generated UUID, current UTC timestamp, and default schema version 1.
     *
     * @param <T> type of the payload
     * @param eventType domain event name in UPPERCASE_SNAKE_CASE
     * @param producer producing service name
     * @param payload typed event payload
     * @return fully populated EventEnvelope instance with eventVersion=1
     */
    public static <T> EventEnvelope<T> of(String eventType, String producer, T payload) {
        return of(eventType, DEFAULT_EVENT_VERSION, producer, payload);
    }

    /**
     * Factory method to create a new EventEnvelope with an auto-generated
     * UUID, default schema version 1 and the given timestamp, so a payload
     * that carries its own instant shares the envelope's clock (US-1051).
     *
     * @param <T> type of the payload
     * @param eventType domain event name in UPPERCASE_SNAKE_CASE
     * @param producer producing service name
     * @param payload typed event payload
     * @param timestamp instant the event happened
     * @return fully populated EventEnvelope instance with eventVersion=1
     */
    public static <T> EventEnvelope<T> of(String eventType, String producer, T payload, Instant timestamp) {
        return new EventEnvelope<>(UUID.randomUUID(), eventType, DEFAULT_EVENT_VERSION,
                timestamp, producer, payload);
    }
}
