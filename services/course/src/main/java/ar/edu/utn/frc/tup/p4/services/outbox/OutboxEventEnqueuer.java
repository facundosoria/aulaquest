package ar.edu.utn.frc.tup.p4.services.outbox;

import ar.edu.utn.frc.tup.p4.entities.IntegrationOutboxEvent;
import ar.edu.utn.frc.tup.p4.repositories.IntegrationOutboxEventRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Stores Kafka envelopes with business changes. */
@Service
public class OutboxEventEnqueuer {

    /** Jackson type token used to read persisted Base64 header maps. */
    private static final TypeReference<Map<String, String>> HEADER_MAP = new TypeReference<>() { };

    /** Repository that persists durable relay records. */
    private final IntegrationOutboxEventRepository repository;
    /** JSON serializer used for the headers map. */
    private final ObjectMapper objectMapper;

    /**
     * Creates the transactional outbox writer.
     * @param outboxRepository persistence of relay records
     * @param mapper JSON serializer for headers
     */
    public OutboxEventEnqueuer(IntegrationOutboxEventRepository outboxRepository, ObjectMapper mapper) {
        this.repository = outboxRepository;
        this.objectMapper = mapper;
    }

    /**
     * Adds a complete, already serialized Kafka envelope to the durable relay queue.
     * @param envelope record details to persist
     */
    @Transactional
    public void enqueue(OutboxEnvelope envelope) {
        Objects.requireNonNull(envelope, "envelope");
        Instant now = Instant.now();
        IntegrationOutboxEvent event = new IntegrationOutboxEvent();
        event.setEventId(Objects.requireNonNull(envelope.eventId(), "eventId"));
        event.setTopic(requireText(envelope.topic(), "topic"));
        event.setMessageKey(requireText(envelope.messageKey(), "messageKey"));
        event.setPayload(requireText(envelope.payload(), "payload"));
        event.setHeadersJson(encodeHeaders(envelope.headers()));
        event.setCreatedAt(now);
        event.setAvailableAt(now);
        repository.save(event);
    }

    final String encodeHeaders(Map<String, byte[]> headers) {
        Map<String, String> encoded = new LinkedHashMap<>();
        if (headers != null) {
            headers.forEach((name, value) -> encoded.put(requireText(name, "header name"),
                    Base64.getEncoder().encodeToString(Objects.requireNonNull(value, "header value"))));
        }
        try {
            return objectMapper.writeValueAsString(encoded);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Kafka headers cannot be serialized", exception);
        }
    }

    static Map<String, byte[]> decodeHeaders(ObjectMapper mapper, String headersJson) {
        try {
            Map<String, String> encoded = mapper.readValue(headersJson, HEADER_MAP);
            Map<String, byte[]> headers = new LinkedHashMap<>();
            encoded.forEach((name, value) -> headers.put(name, Base64.getDecoder().decode(value)));
            return headers;
        } catch (JsonProcessingException | IllegalArgumentException exception) {
            throw new IllegalStateException("Persisted outbox headers are invalid", exception);
        }
    }

    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
