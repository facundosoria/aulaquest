package ar.edu.utn.frc.tup.p4.community.integration.kafka.envelope;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.UUID;

/**
 * Platform event envelope with the contract's snake_case fields. Property names are mapped explicitly
 * because Jackson's default Java property naming uses camelCase.
 *
 * @param eventId {@code event_id}: unique id of the event, reused across retries
 * @param eventType {@code event_type}: type of the event
 * @param eventVersion {@code event_version}: schema version, currently 1
 * @param timestamp {@code timestamp}: UTC instant in ISO-8601 format
 * @param producer {@code producer}: publishing service
 * @param payload {@code payload}: event-specific body
 * @param organizationId {@code organization_id}: owning organization, required by consumers
 */
@SuppressWarnings("PMD.CommentSize")
@JsonIgnoreProperties(ignoreUnknown = true)
public record Envelope(
        @JsonProperty("event_id") String eventId,
        @JsonProperty("event_type") String eventType,
        @JsonProperty("event_version") Integer eventVersion,
        @JsonProperty("timestamp") String timestamp,
        @JsonProperty("producer") String producer,
        @JsonProperty("payload") JsonNode payload,
        @JsonProperty("organization_id") UUID organizationId) {

}
