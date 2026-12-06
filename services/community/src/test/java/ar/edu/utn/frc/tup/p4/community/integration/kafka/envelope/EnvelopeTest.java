package ar.edu.utn.frc.tup.p4.community.integration.kafka.envelope;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class EnvelopeTest {

    private static final String EVENT_ID = "11111111-1111-1111-1111-111111111111";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("Deserializa los seis campos snake_case del contrato de evento")
    void mapsSnakeCaseFieldsFromJson() throws Exception {
        final String json = "{"
                + "\"event_id\":\"" + EVENT_ID + "\","
                + "\"event_type\":\"course.created\","
                + "\"event_version\":1,"
                + "\"timestamp\":\"2026-10-17T00:00:00Z\","
                + "\"producer\":\"tema-14-community-service\","
                + "\"payload\":{\"id\":\"c-1\"}}";

        final Envelope envelope = objectMapper.readValue(json, Envelope.class);

        assertThat(envelope.eventId()).isEqualTo(EVENT_ID);
        assertThat(envelope.eventType()).isEqualTo("course.created");
        assertThat(envelope.eventVersion()).isEqualTo(1);
        assertThat(envelope.timestamp()).isEqualTo("2026-10-17T00:00:00Z");
        assertThat(envelope.producer()).isEqualTo("tema-14-community-service");
        assertThat(envelope.payload().get("id").asText()).isEqualTo("c-1");
    }

    @Test
    @DisplayName("Ignora propiedades desconocidas del envelope")
    void ignoresUnknownProperties() throws Exception {
        final String json = "{"
                + "\"event_type\":\"course.created\","
                + "\"unknown_future_field\":\"whatever\","
                + "\"payload\":{}}";

        final Envelope envelope = objectMapper.readValue(json, Envelope.class);

        assertThat(envelope.eventType()).isEqualTo("course.created");
    }

    @Test
    @DisplayName("Serializa el record de vuelta en snake_case")
    void serializesToSnakeCase() throws Exception {
        final Envelope envelope = new Envelope(EVENT_ID, "course.created", 1,
                "2026-10-17T00:00:00Z", "tema-14-community-service",
                objectMapper.valueToTree(Map.of("id", "c-1")), TestOrganizations.ORGANIZATION_ID);

        final String json = objectMapper.writeValueAsString(envelope);
        final JsonNode node = objectMapper.readTree(json);

        assertThat(node.has("event_id")).isTrue();
        assertThat(node.has("event_version")).isTrue();
        assertThat(node.has("eventId")).isFalse();
    }

    @Test
    @DisplayName("Tolera campos opcionales ausentes sin explotar")
    void toleratesMissingOptionalFields() throws Exception {
        final Envelope envelope = objectMapper.readValue("{\"event_type\":\"course.created\"}",
                Envelope.class);

        assertThat(envelope.eventId()).isNull();
        assertThat(envelope.eventVersion()).isNull();
        assertThat(envelope.producer()).isNull();
        assertThat(envelope.payload()).isNull();
    }
}
