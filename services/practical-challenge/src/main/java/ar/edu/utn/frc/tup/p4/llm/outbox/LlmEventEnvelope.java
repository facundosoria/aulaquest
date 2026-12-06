package ar.edu.utn.frc.tup.p4.llm.outbox;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.UUID;

/**
 * Envelope of the events Practical sends to llm-service. It is the shared bus envelope plus the
 * {@code organization_id} carried for downstream ownership validation; the field repeats the Kafka
 * header of the same name and both come from the organization of the attempt. Consumer enforcement
 * remains a deployment gate before enabling another organization.
 * @param eventId unique id of the event ({@code event_id})
 * @param eventType what happened ({@code event_type})
 * @param eventVersion version of this event type's payload shape ({@code event_version})
 * @param timestamp when the fact happened (ISO-8601, UTC)
 * @param producer name of the service that emitted the event
 * @param organizationId organization that owns the attempt ({@code organization_id})
 * @param payload data of the fact
 * @param <T> the payload of the event
 */
@SuppressWarnings("PMD.CommentSize")
public record LlmEventEnvelope<T>(
        @JsonProperty("event_id") UUID eventId,
        @JsonProperty("event_type") String eventType,
        @JsonProperty("event_version") int eventVersion,
        @JsonProperty("timestamp") Instant timestamp,
        @JsonProperty("producer") String producer,
        @JsonProperty("organization_id") UUID organizationId,
        @JsonProperty("payload") T payload
) {
}
