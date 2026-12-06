package ar.edu.utn.frc.tup.p4.dtos.events;

import ar.edu.utn.frc.tup.p4.configs.MappersConfig;
import ar.edu.utn.frc.tup.p4.listeners.SagaEventParser;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

/**
 * Tests verifying robust tolerance to unknown properties (such as
 * {@code organization_id} from Accounting or other services) in
 * {@link EventEnvelope}, {@link MappersConfig#objectMapper()}, and
 * {@link SagaEventParser} (Issue #304).
 */
@DisplayName("EventEnvelope unknown properties tolerance (Issue #304)")
class EventEnvelopeUnknownPropertiesTest {

    private static final String JSON_WITH_ORGANIZATION_ID = """
            {
              "event_id": "a10f92b4-7e18-4902-8c11-92b8d91c0001",
              "event_type": "HOLD_CREATED",
              "event_version": 1,
              "timestamp": "2026-09-16T22:40:03Z",
              "producer": "accounting-service",
              "organization_id": "0a0a0a0a-0a0a-4a0a-8a0a-0a0a0a0a0a0a",
              "extra_unknown_field": "some-value",
              "payload": {
                "hold_id": "hld-123"
              }
            }
            """;

    @Test
    @DisplayName("Default ObjectMapper deserializes envelope with organization_id via @JsonIgnoreProperties")
    void defaultObjectMapper_toleratesOrganizationIdAndUnknownProperties() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());

        EventEnvelope<Map<String, Object>> envelope = assertDoesNotThrow(() ->
                mapper.readValue(JSON_WITH_ORGANIZATION_ID, new TypeReference<>() {})
        );

        assertThat(envelope).isNotNull();
        assertThat(envelope.eventId()).isEqualTo(UUID.fromString("a10f92b4-7e18-4902-8c11-92b8d91c0001"));
        assertThat(envelope.eventType()).isEqualTo("HOLD_CREATED");
        assertThat(envelope.eventVersion()).isEqualTo(1);
        assertThat(envelope.producer()).isEqualTo("accounting-service");
        assertThat(envelope.payload()).containsEntry("hold_id", "hld-123");
    }

    @Test
    @DisplayName("MappersConfig ObjectMapper deserializes envelope with unknown properties without failure")
    void mappersConfigObjectMapper_toleratesUnknownProperties() {
        ObjectMapper mapper = new MappersConfig().objectMapper();

        EventEnvelope<Map<String, Object>> envelope = assertDoesNotThrow(() ->
                mapper.readValue(JSON_WITH_ORGANIZATION_ID, new TypeReference<>() {})
        );

        assertThat(envelope).isNotNull();
        assertThat(envelope.eventType()).isEqualTo("HOLD_CREATED");
        assertThat(envelope.producer()).isEqualTo("accounting-service");
        assertThat(envelope.payload()).containsEntry("hold_id", "hld-123");
    }

    @Test
    @DisplayName("SagaEventParser parses envelope with organization_id without MalformedEventException")
    void sagaEventParser_toleratesOrganizationIdWithoutMalformedEventException() {
        SagaEventParser parser = new SagaEventParser(new MappersConfig().objectMapper());

        @SuppressWarnings("unchecked")
        EventEnvelope<Map<String, Object>> envelope = assertDoesNotThrow(() ->
                (EventEnvelope<Map<String, Object>>) (EventEnvelope<?>)
                        parser.parse(JSON_WITH_ORGANIZATION_ID, Map.class)
        );

        assertThat(envelope).isNotNull();
        assertThat(envelope.eventType()).isEqualTo("HOLD_CREATED");
        assertThat(envelope.producer()).isEqualTo("accounting-service");
        assertThat(envelope.payload()).containsEntry("hold_id", "hld-123");
    }
}
