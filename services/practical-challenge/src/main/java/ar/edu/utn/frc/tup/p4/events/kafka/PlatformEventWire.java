package ar.edu.utn.frc.tup.p4.events.kafka;

import org.springframework.kafka.support.JacksonMapperUtils;
import tools.jackson.core.StreamWriteFeature;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.UUID;

/** Shared organization projection for both durable Engine Kafka delivery paths. */
public final class PlatformEventWire {
    /** Shared plain-JSON serializer; legacy decimals must never round through double. */
    private static final JsonMapper MAPPER = JacksonMapperUtils.enhancedJsonMapper().rebuild()
            .enable(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
    /** Canonical envelope and transport-header name. */
    public static final String ORGANIZATION_ID = "organization_id";

    private PlatformEventWire() { }

    /**
     * Adds only the missing organization of a legacy body, after the caller has
     * checked its stored owner. Existing organization values must match exactly;
     * they are never replaced. Current bodies retain their original bytes.
     * @param body immutable stored JSON envelope
     * @param organizationId validated outbox owner, null only for global events
     * @return plain JSON text with the same event identity, timestamp and payload
     */
    public static String withOrganization(String body, UUID organizationId) {
        Map<String, Object> envelope = MAPPER.readValue(body, new TypeReference<>() { });
        if (envelope == null) {
            throw new IllegalStateException("Stored platform event is not an envelope");
        }
        String expected = organizationId == null ? null : organizationId.toString();
        if (envelope.containsKey(ORGANIZATION_ID)) {
            if (!java.util.Objects.equals(expected, envelope.get(ORGANIZATION_ID))) {
                throw new IllegalStateException("Stored event and outbox have different organizations");
            }
            return body;
        }
        envelope.put(ORGANIZATION_ID, expected);
        return MAPPER.writeValueAsString(envelope);
    }
}
