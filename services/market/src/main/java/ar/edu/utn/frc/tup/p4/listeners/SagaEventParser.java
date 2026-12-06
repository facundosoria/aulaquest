package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Shared envelope parser for every saga Kafka listener (US-138 T07,
 * saga-messaging spec: "Envelope shape"). Wraps both a JSON syntax failure
 * and an invalid envelope (a missing required field, rejected by
 * {@link EventEnvelope}'s canonical constructor) into
 * {@link MalformedEventException}, which {@code KafkaConfig} registers as
 * non-retryable (KD8): straight to the DLT, no retry.
 */
@Component
public class SagaEventParser {

    /**
     * Mapper used to deserialize the envelope JSON (KD3: plain strings end
     * to end).
     */
    private final ObjectMapper objectMapper;

    /**
     * Builds the parser with its mapper collaborator.
     *
     * @param mapper mapper used to deserialize the envelope JSON
     */
    public SagaEventParser(ObjectMapper mapper) {
        this.objectMapper = mapper;
    }

    /**
     * Reads only the envelope's {@code eventType}, so a listener on a shared
     * topic can route the message before parsing its payload with the
     * matching type (US-6268 T04).
     *
     * @param json raw JSON message body
     * @return the envelope's {@code eventType}
     * @throws MalformedEventException when the JSON cannot be parsed or has
     *         no textual {@code eventType}
     */
    public String eventTypeOf(String json) {
        JsonNode eventType;
        try {
            eventType = objectMapper.readTree(json).get("event_type");
        } catch (RuntimeException | IOException ex) {
            throw new MalformedEventException("Could not parse saga event envelope: " + ex.getMessage(), ex);
        }
        if (eventType == null || !eventType.isTextual() || eventType.asText().isBlank()) {
            throw new MalformedEventException("Saga event envelope has no event_type");
        }
        return eventType.asText();
    }

    /**
     * Reads only the envelope's {@code producer}, so a listener on a shared
     * topic can discard self-published commands before routing or payload
     * deserialization (US-5193 T03, DEC-008).
     *
     * @param json raw JSON message body
     * @return the envelope's {@code producer}
     * @throws MalformedEventException when the JSON cannot be parsed or has
     *         no textual {@code producer}
     */
    public String producerOf(String json) {
        JsonNode producer;
        try {
            producer = objectMapper.readTree(json).get("producer");
        } catch (RuntimeException | IOException ex) {
            throw new MalformedEventException("Could not parse saga event envelope: " + ex.getMessage(), ex);
        }
        if (producer == null || !producer.isTextual() || producer.asText().isBlank()) {
            throw new MalformedEventException("Saga event envelope has no producer");
        }
        return producer.asText();
    }

    /**
     * Parses a raw JSON message into a typed {@link EventEnvelope}.
     *
     * @param <T> type of the domain payload
     * @param json raw JSON message body
     * @param payloadType class of the expected payload type
     * @return the parsed, validated envelope
     * @throws MalformedEventException when the JSON cannot be parsed, or
     *         parses into an envelope missing a required field
     */
    public <T> EventEnvelope<T> parse(String json, Class<T> payloadType) {
        try {
            JavaType envelopeType = objectMapper.getTypeFactory()
                    .constructParametricType(EventEnvelope.class, payloadType);
            return objectMapper.readValue(json, envelopeType);
        } catch (RuntimeException | IOException ex) {
            throw new MalformedEventException("Could not parse saga event envelope: " + ex.getMessage(), ex);
        }
    }

    /**
     * Parses a message and applies its Kafka {@code organization_id} header.
     * When both the header and envelope field are present, they must agree.
     *
     * @param json raw JSON message body
     * @param payloadType class of the expected payload type
     * @param organizationHeader raw Kafka organization header, or {@code null}
     * @param <T> type of the domain payload
     * @return the parsed envelope with its organization when the header is present
     * @throws MalformedEventException when the header is malformed or disagrees with
     *     the envelope
     */
    public <T> EventEnvelope<T> parse(String json, Class<T> payloadType, byte[] organizationHeader) {
        EventEnvelope<T> envelope = parse(json, payloadType);
        if (organizationHeader == null) {
            return envelope;
        }
        String rawOrganizationId = new String(organizationHeader, StandardCharsets.UTF_8);
        UUID headerOrganizationId;
        try {
            headerOrganizationId = UUID.fromString(rawOrganizationId);
        } catch (IllegalArgumentException exception) {
            throw new MalformedEventException("Kafka organization_id header is not a UUID", exception);
        }
        if (!headerOrganizationId.toString().equalsIgnoreCase(rawOrganizationId)) {
            throw new MalformedEventException("Kafka organization_id header is not a canonical UUID");
        }
        if (envelope.organizationId() != null && !envelope.organizationId().equals(headerOrganizationId)) {
            throw new MalformedEventException("Kafka organization_id header does not match the envelope");
        }
        return envelope.withOrganization(headerOrganizationId);
    }
}
