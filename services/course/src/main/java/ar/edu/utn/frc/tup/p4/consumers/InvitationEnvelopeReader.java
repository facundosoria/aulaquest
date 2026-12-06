package ar.edu.utn.frc.tup.p4.consumers;

import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.events.KafkaEventWire;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Reads the envelope of an event from a topic shared by many event types and
 * keeps only the one a listener asked for. Other types are ignored; one that
 * claims to be for it but is malformed, of another version or from another
 * service is rejected, so it is retried and ends in the dead letter topic.
 * The envelope is read in snake_case ignoring unknown fields, so another type
 * or extra fields never send a message to the dead letter topic by itself.
 */
@Component
public class InvitationEnvelopeReader {

    /** Reader of the platform wire format. */
    private final KafkaEventWire wire;

    /**
     * Creates the reader.
     * @param eventWire reader of the platform wire format
     */
    public InvitationEnvelopeReader(KafkaEventWire eventWire) {
        this.wire = eventWire;
    }

    /**
     * Reads an event of the expected type.
     * @param message serialized event envelope
     * @param contract what the listener accepts
     * @param <T> payload type
     * @return the typed envelope, or empty when the event is of another type
     */
    public <T> Optional<EventEnvelope<T>> read(String message, Contract<T> contract) {
        EventEnvelope<JsonNode> envelope = parse(message);
        if (!contract.eventType().equals(envelope.eventType())) {
            return Optional.empty();
        }
        if (envelope.eventVersion() != contract.eventVersion()) {
            throw new IllegalArgumentException(
                    "Unsupported " + contract.eventType() + " event version: " + envelope.eventVersion());
        }
        if (!contract.producer().equals(envelope.producer())) {
            throw new IllegalArgumentException(
                    "Unexpected producer for " + contract.eventType() + ": " + envelope.producer());
        }
        if (envelope.eventId() == null) {
            throw new IllegalArgumentException(contract.eventType() + " event requires event_id");
        }
        return Optional.of(new EventEnvelope<>(envelope.eventId(), envelope.eventType(),
                envelope.eventVersion(), envelope.timestamp(), envelope.producer(),
                envelope.organizationId(), payload(envelope.payload(), contract.payloadType())));
    }

    private EventEnvelope<JsonNode> parse(String message) {
        try {
            EventEnvelope<JsonNode> envelope = wire.readEnvelope(message);
            if (envelope == null) {
                throw new IllegalArgumentException("Event envelope is required");
            }
            return envelope;
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Invalid event envelope", exception);
        }
    }

    private <T> T payload(JsonNode node, Class<T> payloadType) {
        if (node == null || node.isNull()) {
            throw new IllegalArgumentException("Event payload is required");
        }
        try {
            return wire.readPayload(node, payloadType);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Invalid event payload", exception);
        }
    }

    // What a listener accepts: type, version, allowed sender and payload class.
    public record Contract<T>(String eventType, int eventVersion, String producer, Class<T> payloadType) {
    }
}
