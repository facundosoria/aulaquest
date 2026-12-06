package com.utn.tpi.roadmap.events;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T-01.12.2 + contratos-kafka v8 (§2): el envelope del bus serializa y
 * deserializa el ejemplo {@code CHALLENGE_COMPLETED} con los seis campos, en
 * snake_case, y payload tipado.
 */
class EventEnvelopeContractTest {

    /** Ejemplo del contrato en snake_case con los seis campos canónicos. */
    private static final String CHALLENGE_COMPLETED = """
            {
              "event_id": "123e4567-e89b-12d3-a456-426614174000",
              "event_type": "CHALLENGE_COMPLETED",
              "event_version": 1,
              "timestamp": "2026-09-02T19:30:00Z",
              "producer": "challenge-service",
              "payload": {
                "course_id": "0b6f8f5e-6a1e-4d8b-9c55-2f3a1b7c9d01",
                "student_id": "4a8b5f9b-fbc1-4855-8421-1f4dd126cedd",
                "challenge_id": "7d2c1e90-3b4a-4f6d-8e21-9a0b1c2d3e4f",
                "node_id": "c3d4e5f6-a7b8-4c9d-8e0f-1a2b3c4d5e6f",
                "xp": 250,
                "lives": 2,
                "passed": true,
                "consume_vida": true,
                "es_repeticion": false
              }
            }
            """;

    /** Tipo del envelope con el payload del ejemplo. */
    private static final TypeReference<EventEnvelope<ChallengeCompletedPayload>> TYPE = new TypeReference<>() { };

    /** Mismo registro de módulos que el mapper de la aplicación. */
    private static final ObjectMapper MAPPER = JsonMapper.builder().findAndAddModules().build();

    /** Validador de Bean Validation. */
    private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();

    /** Validador compartido por los tests. */
    private static final Validator VALIDATOR = FACTORY.getValidator();

    /**
     * Payload del ejemplo {@code CHALLENGE_COMPLETED} del contrato (wire snake_case).
     * @param courseId curso
     * @param studentId alumno
     * @param challengeId desafío
     * @param nodeId nodo del roadmap
     * @param xp XP ya calculado por el Motor
     * @param lives vidas del alumno
     * @param passed si aprobó
     * @param consumeVida si el intento consume vida
     * @param esRepeticion si es una repetición
     */
    record ChallengeCompletedPayload(@JsonProperty("course_id") UUID courseId,
                                     @JsonProperty("student_id") UUID studentId,
                                     @JsonProperty("challenge_id") UUID challengeId,
                                     @JsonProperty("node_id") UUID nodeId,
                                     @JsonProperty("xp") long xp,
                                     @JsonProperty("lives") int lives,
                                     @JsonProperty("passed") boolean passed,
                                     @JsonProperty("consume_vida") boolean consumeVida,
                                     @JsonProperty("es_repeticion") boolean esRepeticion) {
    }

    /** Cierra la fábrica del validador. */
    @AfterAll
    static void closeFactory() {
        FACTORY.close();
    }

    /**
     * Deserializa el ejemplo con payload tipado y los seis campos.
     * @throws Exception si el JSON no se puede leer
     */
    @Test
    void deserializesChallengeCompletedExample() throws Exception {
        EventEnvelope<ChallengeCompletedPayload> envelope = MAPPER.readValue(CHALLENGE_COMPLETED, TYPE);

        assertEquals(UUID.fromString("123e4567-e89b-12d3-a456-426614174000"), envelope.eventId());
        assertEquals("CHALLENGE_COMPLETED", envelope.eventType());
        assertEquals(1, envelope.eventVersion());
        assertEquals(Instant.parse("2026-09-02T19:30:00Z"), envelope.timestamp());
        assertEquals("challenge-service", envelope.producer());
        assertEquals(250L, envelope.payload().xp());
        assertEquals(UUID.fromString("c3d4e5f6-a7b8-4c9d-8e0f-1a2b3c4d5e6f"), envelope.payload().nodeId());
        assertTrue(envelope.payload().consumeVida());
        assertTrue(envelope.unknownFieldNames().isEmpty());
        assertTrue(VALIDATOR.validate(envelope).isEmpty());
        assertTrue(envelope.isComplete());
    }

    /**
     * Sin {@code event_version} el sobre queda incompleto.
     */
    @Test
    void missingEventVersionIsIncomplete() {
        EventEnvelope<String> envelope = new EventEnvelope<>(UUID.randomUUID(), "CHALLENGE_COMPLETED", null,
                Instant.parse("2026-09-02T19:30:00Z"), "challenge-service", "{}");

        assertFalse(envelope.isComplete());
    }

    /**
     * Serializa en snake_case con los seis campos, timestamp ISO 8601 UTC y sin
     * campos de más (ni helpers), y vuelve igual.
     * @throws Exception si el JSON no se puede escribir o leer
     */
    @Test
    void serializesBackToTheContractShape() throws Exception {
        EventEnvelope<ChallengeCompletedPayload> envelope = MAPPER.readValue(CHALLENGE_COMPLETED, TYPE);

        String json = MAPPER.writeValueAsString(envelope);

        assertEquals(MAPPER.readTree(CHALLENGE_COMPLETED), MAPPER.readTree(json));
        assertEquals(envelope, MAPPER.readValue(json, TYPE));
    }

    /**
     * El camelCase ya no se lee (contratos-kafka v8, tpi-roadmap#182/#185).
     * @throws Exception si el JSON no se puede leer
     */
    @Test
    void rejectsCamelCaseEnvelope() throws Exception {
        String camel = CHALLENGE_COMPLETED.replace("\"event_id\"", "\"eventId\"")
                .replace("\"event_type\"", "\"eventType\"")
                .replace("\"event_version\"", "\"eventVersion\"");

        EventEnvelope<JsonNode> envelope = MAPPER.readValue(camel, new TypeReference<>() { });

        assertFalse(envelope.isComplete());
    }

    /**
     * Un {@code eventType} que no es SNAKE en mayúsculas no pasa la validación.
     */
    @Test
    void rejectsNonSnakeEventType() {
        EventEnvelope<String> kebab = new EventEnvelope<>(UUID.randomUUID(), "STUDENT-REGISTERED", 1,
                Instant.parse("2026-09-02T19:30:00Z"), "roadmap-service", "{}");
        EventEnvelope<String> lower = new EventEnvelope<>(UUID.randomUUID(), "challengeCompleted", 1,
                Instant.parse("2026-09-02T19:30:00Z"), "roadmap-service", "{}");

        assertFalse(VALIDATOR.validate(kebab).isEmpty());
        assertFalse(VALIDATOR.validate(lower).isEmpty());
    }
}
