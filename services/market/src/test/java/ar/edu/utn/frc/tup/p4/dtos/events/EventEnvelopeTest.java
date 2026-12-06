package ar.edu.utn.frc.tup.p4.dtos.events;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link EventEnvelope}.
 */
class EventEnvelopeTest {

    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        objectMapper.registerModule(new JavaTimeModule());
    }

    @Test
    @DisplayName("Should correctly instantiate record with canonical constructor")
    void testCanonicalConstructor() {
        UUID eventId = UUID.randomUUID();
        String eventType = "HOLD_CREATE_REQUESTED";
        int eventVersion = 1;
        Instant now = Instant.now();
        String producer = "team-09-market";
        Map<String, Object> payload = Map.of("orderId", "ORD-123", "amount", 350);

        EventEnvelope<Map<String, Object>> envelope = new EventEnvelope<>(
                eventId,
                eventType,
                eventVersion,
                now,
                producer,
                payload
        );

        assertEquals(eventId, envelope.eventId());
        assertEquals(eventType, envelope.eventType());
        assertEquals(eventVersion, envelope.eventVersion());
        assertEquals(now, envelope.timestamp());
        assertEquals(producer, envelope.producer());
        assertEquals(payload, envelope.payload());
    }

    @Test
    @DisplayName("Should throw exception when canonical constructor receives invalid arguments")
    void testCanonicalConstructorValidations() {
        UUID eventId = UUID.randomUUID();
        Instant now = Instant.now();

        assertThatThrownBy(() -> new EventEnvelope<>(null, "TYPE", 1, now, "prod", "data"))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("eventId");

        assertThatThrownBy(() -> new EventEnvelope<>(eventId, null, 1, now, "prod", "data"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("eventType");

        assertThatThrownBy(() -> new EventEnvelope<>(eventId, "   ", 1, now, "prod", "data"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("eventType");

        assertThatThrownBy(() -> new EventEnvelope<>(eventId, "TYPE", 0, now, "prod", "data"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("eventVersion");

        assertThatThrownBy(() -> new EventEnvelope<>(eventId, "TYPE", -1, now, "prod", "data"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("eventVersion");

        assertThatThrownBy(() -> new EventEnvelope<>(eventId, "TYPE", 1, null, "prod", "data"))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("timestamp");

        assertThatThrownBy(() -> new EventEnvelope<>(eventId, "TYPE", 1, now, null, "data"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("producer");

        assertThatThrownBy(() -> new EventEnvelope<>(eventId, "TYPE", 1, now, "   ", "data"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("producer");
    }

    @Test
    @DisplayName("Should create valid envelope using static factory methods")
    void testFactoryMethods() {
        String eventType = "PURCHASE_CONFIRMED";
        String producer = "team-09-market";
        String payload = "test-payload";

        EventEnvelope<String> withVersion = EventEnvelope.of(eventType, 2, producer, payload);
        assertNotNull(withVersion.eventId());
        assertEquals(eventType, withVersion.eventType());
        assertEquals(2, withVersion.eventVersion());
        assertNotNull(withVersion.timestamp());
        assertEquals(producer, withVersion.producer());
        assertEquals(payload, withVersion.payload());

        EventEnvelope<String> defaultVersion = EventEnvelope.of(eventType, producer, payload);
        assertNotNull(defaultVersion.eventId());
        assertEquals(eventType, defaultVersion.eventType());
        assertEquals(1, defaultVersion.eventVersion());
        assertNotNull(defaultVersion.timestamp());
        assertEquals(producer, defaultVersion.producer());
        assertEquals(payload, defaultVersion.payload());
    }

    @Test
    @DisplayName("Should serialize and deserialize correctly with Jackson JSON including ISO-8601 timestamp")
    void testJsonSerializationDeserialization() throws Exception {
        UUID eventId = UUID.fromString("a10f92b4-7e18-4902-8c11-92b8d91c0001");
        String eventType = "ITEM_PROVISION_REQUESTED";
        int eventVersion = 1;
        Instant timestamp = Instant.parse("2026-09-16T22:40:03Z");
        String producer = "team-09-market";
        Map<String, Object> payload = Map.of(
                "orderId", "ord-88391a",
                "studentId", "usr-4821",
                "courseId", "COURSE_PROG4_2026"
        );

        EventEnvelope<Map<String, Object>> original = new EventEnvelope<>(
                eventId,
                eventType,
                eventVersion,
                timestamp,
                producer,
                payload
        );

        String json = objectMapper.writeValueAsString(original);
        assertThat(json).contains("\"event_id\":\"a10f92b4-7e18-4902-8c11-92b8d91c0001\"");
        assertThat(json).contains("\"event_type\":\"ITEM_PROVISION_REQUESTED\"");
        assertThat(json).contains("\"event_version\":1");
        assertThat(json).contains("\"timestamp\":\"2026-09-16T22:40:03Z\"");
        assertThat(json).contains("\"producer\":\"team-09-market\"");

        EventEnvelope<Map<String, Object>> deserialized = objectMapper.readValue(
                json,
                new TypeReference<>() {}
        );

        assertEquals(original.eventId(), deserialized.eventId());
        assertEquals(original.eventType(), deserialized.eventType());
        assertEquals(original.eventVersion(), deserialized.eventVersion());
        assertEquals(original.timestamp(), deserialized.timestamp());
        assertEquals(original.producer(), deserialized.producer());
        assertEquals(original.payload(), deserialized.payload());
    }

    @Test
    @DisplayName("Should serialize timestamp as ISO-8601 string even if WRITE_DATES_AS_TIMESTAMPS is enabled")
    void testTimestampSerializationFormatGuaranteed() throws Exception {
        ObjectMapper mapperWithTimestamps = new ObjectMapper();
        mapperWithTimestamps.registerModule(new JavaTimeModule());
        mapperWithTimestamps.enable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

        Instant timestamp = Instant.parse("2026-09-20T15:30:00Z");
        EventEnvelope<String> envelope = new EventEnvelope<>(
                UUID.randomUUID(),
                "ANY_EVENT",
                1,
                timestamp,
                "team-09-market",
                "payload"
        );

        String json = mapperWithTimestamps.writeValueAsString(envelope);
        assertThat(json).contains("\"timestamp\":\"2026-09-20T15:30:00Z\"");
    }

    @Test
    @DisplayName("Should fail fast on deserialization when required fields are missing")
    void testDeserializationFailsFastOnMissingFields() {
        String missingEventTypeJson = """
                {
                    "event_id": "a10f92b4-7e18-4902-8c11-92b8d91c0001",
                    "event_version": 1,
                    "timestamp": "2026-09-16T22:40:03Z",
                    "producer": "team-09-market",
                    "payload": "data"
                }
                """;
        assertThatThrownBy(() -> objectMapper.readValue(missingEventTypeJson, new TypeReference<EventEnvelope<String>>() {}))
                .isInstanceOf(JsonProcessingException.class);

        String missingEventIdJson = """
                {
                    "event_type": "HOLD_CREATED",
                    "event_version": 1,
                    "timestamp": "2026-09-16T22:40:03Z",
                    "producer": "team-09-market",
                    "payload": "data"
                }
                """;
        assertThatThrownBy(() -> objectMapper.readValue(missingEventIdJson, new TypeReference<EventEnvelope<String>>() {}))
                .isInstanceOf(JsonProcessingException.class);

        String missingProducerJson = """
                {
                    "event_id": "a10f92b4-7e18-4902-8c11-92b8d91c0001",
                    "event_type": "HOLD_CREATED",
                    "event_version": 1,
                    "timestamp": "2026-09-16T22:40:03Z",
                    "payload": "data"
                }
                """;
        assertThatThrownBy(() -> objectMapper.readValue(missingProducerJson, new TypeReference<EventEnvelope<String>>() {}))
                .isInstanceOf(JsonProcessingException.class);
    }

    @Test
    @DisplayName("Should verify equals, hashCode and toString implementations")
    void testEqualsAndHashCode() {
        UUID eventId = UUID.randomUUID();
        Instant timestamp = Instant.now();

        EventEnvelope<String> e1 = new EventEnvelope<>(eventId, "TYPE", 1, timestamp, "producer", "data");
        EventEnvelope<String> e2 = new EventEnvelope<>(eventId, "TYPE", 1, timestamp, "producer", "data");
        EventEnvelope<String> e3 = new EventEnvelope<>(UUID.randomUUID(), "TYPE", 1, timestamp, "producer", "data");

        assertEquals(e1, e2);
        assertEquals(e1.hashCode(), e2.hashCode());
        assertNotEquals(e1, e3);
        assertTrue(e1.toString().contains("eventVersion=1"));
    }

    @Test
    @DisplayName("Should serialize fields in exact order according to contratos-kafka v8")
    void testSerializationPropertyOrder() throws Exception {
        UUID eventId = UUID.fromString("a10f92b4-7e18-4902-8c11-92b8d91c0001");
        Instant timestamp = Instant.parse("2026-09-16T22:40:03Z");
        EventEnvelope<String> envelope = new EventEnvelope<>(
                eventId, "LIFE_PURCHASE_CONFIRMED", 1, timestamp, "market-service", "data");

        String json = objectMapper.writeValueAsString(envelope);
        assertThat(json).isEqualTo(
                "{\"event_id\":\"a10f92b4-7e18-4902-8c11-92b8d91c0001\","
                        + "\"event_type\":\"LIFE_PURCHASE_CONFIRMED\","
                        + "\"event_version\":1,"
                        + "\"timestamp\":\"2026-09-16T22:40:03Z\","
                        + "\"producer\":\"market-service\","
                        + "\"payload\":\"data\"}");
    }

    @Test
    @DisplayName("organization_id is read when present and left null on a legacy envelope")
    void organizationId_isTolerantOnRead() throws Exception {
        UUID organization = UUID.fromString("0a0a0a0a-0a0a-4a0a-8a0a-0a0a0a0a0a0a");
        String base = "{\"event_id\":\"a10f92b4-7e18-4902-8c11-92b8d91c0001\",\"event_type\":\"HOLD_CREATED\","
                + "\"event_version\":1,\"timestamp\":\"2026-09-16T22:40:03Z\",\"producer\":\"p\"%s,\"payload\":\"d\"}";

        EventEnvelope<String> carrying = objectMapper.readValue(
                String.format(base, ",\"organization_id\":\"" + organization + "\""), new TypeReference<>() {});
        EventEnvelope<String> legacy = objectMapper.readValue(String.format(base, ""), new TypeReference<>() {});
        EventEnvelope<String> explicitNull = objectMapper.readValue(
                String.format(base, ",\"organization_id\":null"), new TypeReference<>() {});

        assertThat(carrying.organizationId()).isEqualTo(organization);
        assertThat(legacy.organizationId()).isNull();
        assertThat(explicitNull.organizationId()).isNull();
    }

    @Test
    @DisplayName("organization_id travels in snake_case between producer and payload, and is omitted when null")
    void organizationId_serializesInSnakeCaseBetweenProducerAndPayload() throws Exception {
        UUID organization = UUID.fromString("0a0a0a0a-0a0a-4a0a-8a0a-0a0a0a0a0a0a");
        EventEnvelope<String> envelope = new EventEnvelope<>(UUID.fromString("a10f92b4-7e18-4902-8c11-92b8d91c0001"),
                "LIFE_PURCHASE_CONFIRMED", 1, Instant.parse("2026-09-16T22:40:03Z"), "market-service", "data");

        assertThat(objectMapper.writeValueAsString(envelope)).doesNotContain("organization");
        assertThat(objectMapper.writeValueAsString(envelope.withOrganization(organization))).isEqualTo(
                "{\"event_id\":\"a10f92b4-7e18-4902-8c11-92b8d91c0001\","
                        + "\"event_type\":\"LIFE_PURCHASE_CONFIRMED\","
                        + "\"event_version\":1,"
                        + "\"timestamp\":\"2026-09-16T22:40:03Z\","
                        + "\"producer\":\"market-service\","
                        + "\"organization_id\":\"0a0a0a0a-0a0a-4a0a-8a0a-0a0a0a0a0a0a\","
                        + "\"payload\":\"data\"}");
    }

    @Test
    @DisplayName("withOrganization keeps the same event, accepts the same organization and refuses another one")
    void withOrganization_shouldKeepTheEventAndRefuseAnotherOrganization() {
        UUID organization = UUID.randomUUID();
        EventEnvelope<String> envelope = EventEnvelope.of("TYPE", "producer", "data");

        EventEnvelope<String> stamped = envelope.withOrganization(organization);

        assertThat(stamped.eventId()).isEqualTo(envelope.eventId());
        assertThat(stamped.payload()).isEqualTo("data");
        assertThat(stamped.withOrganization(organization)).isEqualTo(stamped);
        assertThatThrownBy(() -> stamped.withOrganization(UUID.randomUUID()))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> envelope.withOrganization(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("of(type, producer, payload, timestamp): uses the given timestamp, version 1 and a fresh eventId")
    void ofWithTimestamp_shouldUseGivenTimestampAndDefaultVersion() {
        Instant timestamp = Instant.parse("2026-10-10T15:30:00Z");

        EventEnvelope<String> envelope = EventEnvelope.of("PURCHASE_CONFIRMED", "market-service", "data", timestamp);

        assertThat(envelope.timestamp()).isEqualTo(timestamp);
        assertThat(envelope.eventVersion()).isEqualTo(1);
        assertThat(envelope.eventId()).isNotNull();
        assertThat(envelope.eventType()).isEqualTo("PURCHASE_CONFIRMED");
        assertThat(envelope.producer()).isEqualTo("market-service");
        assertThat(envelope.payload()).isEqualTo("data");
    }

    @Test
    @DisplayName("Should tolerate unknown properties such as organization_id during deserialization")
    void testDeserializationToleratesUnknownProperties() throws Exception {
        String jsonWithUnknownFields = """
                {
                    "event_id": "a10f92b4-7e18-4902-8c11-92b8d91c0001",
                    "event_type": "HOLD_CREATED",
                    "event_version": 1,
                    "timestamp": "2026-09-16T22:40:03Z",
                    "producer": "accounting-service",
                    "organization_id": "0a0a0a0a-0a0a-4a0a-8a0a-0a0a0a0a0a0a",
                    "extra_additive_field": "some-value",
                    "payload": {
                        "hold_id": "hld-123"
                    }
                }
                """;

        EventEnvelope<Map<String, Object>> envelope = objectMapper.readValue(
                jsonWithUnknownFields,
                new TypeReference<>() {}
        );

        assertNotNull(envelope);
        assertEquals(UUID.fromString("a10f92b4-7e18-4902-8c11-92b8d91c0001"), envelope.eventId());
        assertEquals("HOLD_CREATED", envelope.eventType());
        assertEquals(1, envelope.eventVersion());
        assertEquals(Instant.parse("2026-09-16T22:40:03Z"), envelope.timestamp());
        assertEquals("accounting-service", envelope.producer());
        assertEquals(Map.of("hold_id", "hld-123"), envelope.payload());
    }
}
