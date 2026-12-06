package ar.edu.utn.frc.tup.p4.events;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.stereotype.Component;

/**
 * Wire format of every Kafka event this service publishes or consumes
 * (contratos-kafka v8): snake_case in the envelope and in the payload, dates
 * as ISO-8601 and unknown fields ignored on read. The keys of a map, such as
 * the template variables of a mail request, are not renamed. The mapper is
 * private on purpose: the Spring MVC ObjectMapper keeps serving HTTP.
 */
@Component
public class KafkaEventWire {

    /** Envelope type read from the broker before its payload is typed. */
    private static final TypeReference<EventEnvelope<JsonNode>> RAW_ENVELOPE = new TypeReference<>() { };

    /** Serializer configured with the platform wire format. */
    private final ObjectMapper mapper;

    /**
     * Creates the Kafka wire serializer.
     */
    public KafkaEventWire() {
        this.mapper = JsonMapper.builder()
                .addModule(new JavaTimeModule())
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
    }

    /**
     * Serializes an envelope as the JSON text that travels on the topic.
     * @param event envelope to serialize
     * @return the serialized envelope
     * @throws IllegalStateException if the envelope cannot be serialized
     */
    public String serialize(EventEnvelope<?> event) {
        try {
            return mapper.writeValueAsString(event);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(
                    "Could not serialize event " + event.eventType(), exception);
        }
    }

    /**
     * Reads the envelope of a message, leaving the payload untyped until the
     * listener knows the event is for it.
     * @param message serialized envelope received from the broker
     * @return the envelope, or null when the message is the JSON literal null
     * @throws JsonProcessingException if the message is not a valid envelope
     */
    public EventEnvelope<JsonNode> readEnvelope(String message) throws JsonProcessingException {
        return mapper.readValue(message, RAW_ENVELOPE);
    }

    /**
     * Types the payload of an envelope already read.
     * @param payload payload node of the envelope
     * @param payloadType contract record of the payload
     * @param <T> payload type
     * @return the typed payload
     * @throws JsonProcessingException if the payload does not match the contract
     */
    public <T> T readPayload(JsonNode payload, Class<T> payloadType) throws JsonProcessingException {
        return mapper.treeToValue(payload, payloadType);
    }
}
