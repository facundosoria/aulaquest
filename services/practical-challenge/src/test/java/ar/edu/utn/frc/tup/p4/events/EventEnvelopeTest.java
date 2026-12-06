package ar.edu.utn.frc.tup.p4.events;

import ar.edu.utn.frc.tup.p4.events.kafka.ChallengeCorrectedPayload;

import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.serializer.JacksonJsonDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The canonical envelope of the bus: it keeps its typed payload and its
 * version through a round trip, and its JSON has the field names of the contract.
 */
class EventEnvelopeTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final Instant WHEN = Instant.parse("2026-09-27T10:15:30Z");

    private final UUID eventId = UUID.randomUUID();
    private final UUID correctionId = UUID.randomUUID();
    private final UUID organizationId = UUID.randomUUID();

    @Test
    void theJsonHasTheSnakeCaseFieldsOfTheBusContract() throws Exception {
        String json = MAPPER.writeValueAsString(envelope(new BigDecimal("87.50"), "COMPLETED"));

        JsonNode tree = MAPPER.readTree(json);
        assertEquals(eventId.toString(), tree.get("event_id").asString());
        assertEquals("CHALLENGE_CORRECTED", tree.get("event_type").asString());
        assertEquals(1, tree.get("event_version").asInt());
        assertEquals("2026-09-27T10:15:30Z", tree.get("timestamp").asString());
        assertEquals("tema-05-desafios-practicos", tree.get("producer").asString());
        assertEquals(organizationId.toString(), tree.get("organization_id").asString());
        assertEquals("attempt-1", tree.get("payload").get("attempt_id").asString());
        assertEquals(correctionId.toString(), tree.get("payload").get("correction_id").asString());
        assertEquals("COMPLETED", tree.get("payload").get("status").asString());
    }

    @Test
    void aRoundTripKeepsTheTypedPayload() throws Exception {
        String json = MAPPER.writeValueAsString(envelope(new BigDecimal("87.50"), "COMPLETED"));

        EventEnvelope<ChallengeCorrectedPayload> read = MAPPER.readValue(json,
                new TypeReference<EventEnvelope<ChallengeCorrectedPayload>>() { });

        assertEquals(eventId, read.eventId());
        assertEquals(1, read.eventVersion());
        assertEquals(WHEN, read.timestamp());
        assertEquals(organizationId, read.organizationId());
        assertEquals("attempt-1", read.payload().attemptId());
        assertEquals(0, new BigDecimal("87.50").compareTo(read.payload().quality()));
        assertEquals("COMPLETED", read.payload().status());
        assertEquals(correctionId, read.payload().correctionId());
    }

    @Test
    void aMissingQualityTravelsAsNull() throws Exception {
        String json = MAPPER.writeValueAsString(envelope(null, "NO_COMPILE"));

        EventEnvelope<ChallengeCorrectedPayload> read = MAPPER.readValue(json,
                new TypeReference<EventEnvelope<ChallengeCorrectedPayload>>() { });

        assertNull(read.payload().quality());
        assertEquals("NO_COMPILE", read.payload().status());
    }

    @Test
    void theKafkaSerializerAndDeserializerRoundTripIt() {
        try (JacksonJsonSerializer<EventEnvelope<ChallengeCorrectedPayload>> serializer = new JacksonJsonSerializer<>();
                JacksonJsonDeserializer<EventEnvelope<ChallengeCorrectedPayload>> deserializer =
                        new JacksonJsonDeserializer<>(new TypeReference<EventEnvelope<ChallengeCorrectedPayload>>() { },
                                false)) {
            serializer.setAddTypeInfo(false);
            deserializer.addTrustedPackages("ar.edu.utn.frc.tup.p4.*");

            byte[] bytes = serializer.serialize("topic", envelope(new BigDecimal("50.00"), "COMPLETED"));
            EventEnvelope<ChallengeCorrectedPayload> read = deserializer.deserialize("topic", bytes);

            assertEquals(eventId, read.eventId());
            assertEquals("attempt-1", read.payload().attemptId());
            assertEquals(0, new BigDecimal("50.00").compareTo(read.payload().quality()));
        }
    }

    @Test
    void anEventStoredBeforeCorrectionIdExistedReadsItAsNull() throws Exception {
        String json = "{\"event_id\":\"" + eventId + "\",\"event_type\":\"CHALLENGE_CORRECTED\","
                + "\"event_version\":1,\"timestamp\":\"2026-09-27T10:15:30Z\",\"producer\":\"p\","
                + "\"payload\":{\"attempt_id\":\"attempt-1\",\"quality\":10,\"status\":\"COMPLETED\"}}";

        EventEnvelope<ChallengeCorrectedPayload> read = MAPPER.readValue(json,
                new TypeReference<EventEnvelope<ChallengeCorrectedPayload>>() { });

        assertEquals("attempt-1", read.payload().attemptId());
        assertNull(read.payload().correctionId());
        assertNull(read.payload().criteria());
    }

    private EventEnvelope<ChallengeCorrectedPayload> envelope(BigDecimal quality, String status) {
        return new EventEnvelope<>(eventId, "CHALLENGE_CORRECTED", 1, WHEN, "tema-05-desafios-practicos",
                new ChallengeCorrectedPayload("attempt-1", quality, status, correctionId), organizationId);
    }
}
