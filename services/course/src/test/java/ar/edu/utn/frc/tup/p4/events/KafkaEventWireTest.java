package ar.edu.utn.frc.tup.p4.events;

import ar.edu.utn.frc.tup.p4.events.UserEventPayloads.StudentRegistered;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pins the Kafka wire format: snake_case, ISO-8601 dates and unknown fields ignored. */
class KafkaEventWireTest {

    private static final String EVENT_ID = "4b0f5c7e-0000-0000-0000-000000000000";

    private static final String USER_ID = "9f1c2a4e-1111-2222-3333-444455556666";

    private final KafkaEventWire wire = new KafkaEventWire();

    @Test
    void writesTheTimestampAsIsoText() throws Exception {
        EventEnvelope<String> event = new EventEnvelope<>(UUID.fromString(EVENT_ID), "TEST_EVENT", 1,
                Instant.parse("2026-10-11T12:00:00Z"), "tema-02-cursos-matricula", "x");

        JsonNode root = new ObjectMapper().readTree(wire.serialize(event));

        assertTrue(root.path("timestamp").isTextual(), "an epoch number breaks every consumer");
        assertEquals("2026-10-11T12:00:00Z", root.path("timestamp").asText());
        assertEquals(EVENT_ID, root.path("event_id").asText());
    }

    @Test
    void doesNotRenameTheKeysOfAMap() throws Exception {
        EventEnvelope<Map<String, String>> event = new EventEnvelope<>(UUID.fromString(EVENT_ID), "EMAIL_X", 1,
                Instant.parse("2026-10-11T12:00:00Z"), "tema-02-cursos-matricula", Map.of("firstNames", "Ana"));

        JsonNode root = new ObjectMapper().readTree(wire.serialize(event));

        assertEquals("Ana", root.path("payload").path("firstNames").asText());
    }

    @Test
    void readsASnakeCaseEnvelopeAndItsPayload() throws Exception {
        EventEnvelope<JsonNode> envelope = wire.readEnvelope("""
                {"event_id":"%s","event_type":"STUDENT_REGISTERED","event_version":1,
                 "timestamp":"2026-09-27T05:00:00Z","producer":"tema-01-users-service",
                 "payload":{"user_id":"%s","student_number":"412345"}}
                """.formatted(EVENT_ID, USER_ID));

        assertEquals(UUID.fromString(EVENT_ID), envelope.eventId());
        assertEquals("STUDENT_REGISTERED", envelope.eventType());
        assertEquals(1, envelope.eventVersion());
        assertEquals(Instant.parse("2026-09-27T05:00:00Z"), envelope.timestamp());
        StudentRegistered payload = wire.readPayload(envelope.payload(), StudentRegistered.class);
        assertEquals(UUID.fromString(USER_ID), payload.userId());
        assertEquals("412345", payload.studentNumber());
    }

    @Test
    void ignoresUnknownFieldsInTheEnvelopeAndInThePayload() throws Exception {
        EventEnvelope<JsonNode> envelope = wire.readEnvelope("""
                {"event_id":"%s","event_type":"STUDENT_REGISTERED","event_version":1,
                 "timestamp":"2026-09-27T05:00:00Z","producer":"tema-01-users-service","trace_id":"abc",
                 "payload":{"user_id":"%s","registered_at":"2026-09-27T05:00:00Z"}}
                """.formatted(EVENT_ID, USER_ID));

        StudentRegistered payload = wire.readPayload(envelope.payload(), StudentRegistered.class);

        assertEquals(UUID.fromString(USER_ID), payload.userId());
    }

    @Test
    void aCamelCaseEnvelopeIsNotRecognized() throws Exception {
        EventEnvelope<JsonNode> envelope = wire.readEnvelope("""
                {"eventId":"%s","eventType":"STUDENT_REGISTERED","eventVersion":1,
                 "timestamp":"2026-09-27T05:00:00Z","producer":"tema-01-users-service","payload":{}}
                """.formatted(EVENT_ID));

        assertNull(envelope.eventType(), "only snake_case travels since contratos-kafka v8");
        assertNull(envelope.eventId());
    }

    @Test
    void rejectsAMessageThatIsNotJson() {
        assertThrows(JsonProcessingException.class, () -> wire.readEnvelope("not json"));
    }

    @Test
    void serializesAndDeserializesOrganizationIdInSnakeCase() throws Exception {
        UUID orgId = UUID.randomUUID();
        EventEnvelope<String> eventWithOrg = new EventEnvelope<>(
                UUID.fromString(EVENT_ID), "TEST_EVENT", 1,
                Instant.parse("2026-10-11T12:00:00Z"), "tema-02-cursos", orgId, "payload");

        String json = wire.serialize(eventWithOrg);
        JsonNode root = new ObjectMapper().readTree(json);
        assertEquals(orgId.toString(), root.path("organization_id").asText());

        EventEnvelope<JsonNode> readEnvelope = wire.readEnvelope(json);
        assertEquals(orgId, readEnvelope.organizationId());

        // When null, organization_id is omitted
        EventEnvelope<String> eventWithoutOrg = new EventEnvelope<>(
                UUID.fromString(EVENT_ID), "TEST_EVENT", 1,
                Instant.parse("2026-10-11T12:00:00Z"), "tema-02-cursos", "payload");
        String jsonWithoutOrg = wire.serialize(eventWithoutOrg);
        JsonNode rootWithoutOrg = new ObjectMapper().readTree(jsonWithoutOrg);
        assertTrue(rootWithoutOrg.path("organization_id").isMissingNode());
    }
}
