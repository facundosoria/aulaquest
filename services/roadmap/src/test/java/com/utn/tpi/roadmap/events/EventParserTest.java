package com.utn.tpi.roadmap.events;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code EventParser}: sobre canónico de 6 campos en snake_case
 * (contratos-kafka v8, §2). Lo malformado, el camelCase y {@code event_version}
 * ausente o distinto del entero 1 van a DLT como {@link NonRetryableEventException}.
 */
class EventParserTest {

    private static final String VALID = """
            {
              "event_id": "123e4567-e89b-12d3-a456-426614174000",
              "event_type": "CHALLENGE_COMPLETED",
              "event_version": 1,
              "timestamp": "2026-09-27T15:30:00Z",
              "producer": "tema-03-challenges-service",
              "payload": {"xp": 250}
            }
            """;

    @Test
    void parsesValidSnakeCaseEnvelope() {
        EventParser.ParsedEnvelope envelope = EventParser.parse(VALID);

        assertEquals(UUID.fromString("123e4567-e89b-12d3-a456-426614174000"), envelope.eventId());
        assertEquals("CHALLENGE_COMPLETED", envelope.eventType());
        assertEquals("tema-03-challenges-service", envelope.producer());
        assertEquals(250, envelope.payload().get("xp").asInt());
        assertTrue(envelope.unknownFields().isEmpty());
    }

    @Test
    void rejectsCamelCaseEnvelope() {
        String camel = VALID.replace("\"event_id\"", "\"eventId\"")
                .replace("\"event_type\"", "\"eventType\"")
                .replace("\"event_version\"", "\"eventVersion\"");

        assertThrows(NonRetryableEventException.class, () -> EventParser.parse(camel));
    }

    @Test
    void collectsUnknownEnvelopeFields() {
        EventParser.ParsedEnvelope envelope = EventParser.parse(
                VALID.replace("\"payload\"", "\"extra\": true, \"payload\""));

        assertTrue(envelope.unknownFields().contains("extra"));
    }

    @Test
    void resolvesOrganizationFromEnvelopeOrKafkaHeader() {
        UUID organizationId = UUID.fromString("00000000-0000-4000-8000-000000000002");
        EventParser.ParsedEnvelope fromEnvelope = EventParser.parse(
                VALID.replace("\"payload\"", "\"organization_id\": \"" + organizationId + "\", \"payload\""));
        EventParser.ParsedEnvelope fromHeader = EventParser.parse(VALID, organizationId.toString());

        assertEquals(organizationId, fromEnvelope.organizationId());
        assertEquals(organizationId, fromHeader.organizationId());
        assertTrue(fromEnvelope.unknownFields().isEmpty());
    }

    @Test
    void rejectsInvalidOrConflictingOrganizationHeader() {
        UUID firstOrganizationId = UUID.fromString("00000000-0000-4000-8000-000000000002");
        UUID secondOrganizationId = UUID.fromString("00000000-0000-4000-8000-000000000003");
        String envelope = VALID.replace("\"payload\"", "\"organization_id\": \"" + firstOrganizationId
                + "\", \"payload\"");

        assertThrows(NonRetryableEventException.class, () -> EventParser.parse(VALID, "invalid"));
        assertThrows(NonRetryableEventException.class,
                () -> EventParser.parse(envelope, secondOrganizationId.toString()));
    }

    @Test
    void rejectsUnreadableOrEmptyMessages() {
        assertThrows(NonRetryableEventException.class, () -> EventParser.parse("{no es json"));
        assertThrows(NonRetryableEventException.class, () -> EventParser.parse(""));
        assertThrows(NonRetryableEventException.class, () -> EventParser.parse(null));
    }

    @Test
    void rejectsMissingOrInvalidEventId() {
        assertThrows(NonRetryableEventException.class,
                () -> EventParser.parse(VALID.replace("\"event_id\": \"123e4567-e89b-12d3-a456-426614174000\",", "")));
        assertThrows(NonRetryableEventException.class,
                () -> EventParser.parse(VALID.replace("123e4567-e89b-12d3-a456-426614174000", "no-uuid")));
    }

    @Test
    void rejectsNonCanonicalEventType() {
        assertThrows(NonRetryableEventException.class,
                () -> EventParser.parse(VALID.replace("CHALLENGE_COMPLETED", "challengeCompleted")));
        assertThrows(NonRetryableEventException.class,
                () -> EventParser.parse(VALID.replace("CHALLENGE_COMPLETED", "CHALLENGE-COMPLETED")));
        assertThrows(NonRetryableEventException.class,
                () -> EventParser.parse(VALID.replace("\"event_type\": \"CHALLENGE_COMPLETED\",", "")));
    }

    @Test
    void rejectsMissingStringOrDecimalEventVersion() {
        assertThrows(NonRetryableEventException.class,
                () -> EventParser.parse(VALID.replace("\"event_version\": 1,", "")));
        assertThrows(NonRetryableEventException.class,
                () -> EventParser.parse(VALID.replace("\"event_version\": 1,", "\"event_version\": \"1\",")));
        assertThrows(NonRetryableEventException.class,
                () -> EventParser.parse(VALID.replace("\"event_version\": 1,", "\"event_version\": 2,")));
        assertThrows(NonRetryableEventException.class,
                () -> EventParser.parse(VALID.replace("\"event_version\": 1,", "\"event_version\": 1.0,")));
    }

    @Test
    void rejectsNonStringTimestamp() {
        assertThrows(NonRetryableEventException.class,
                () -> EventParser.parse(VALID.replace("\"2026-09-27T15:30:00Z\"", "1758989400")));
        assertThrows(NonRetryableEventException.class,
                () -> EventParser.parse(VALID.replace("\"2026-09-27T15:30:00Z\"", "\"2026-09-27\"")));
    }

    @Test
    void rejectsMissingProducerOrPayload() {
        assertThrows(NonRetryableEventException.class,
                () -> EventParser.parse(VALID.replace("\"producer\": \"tema-03-challenges-service\",", "")));
        assertThrows(NonRetryableEventException.class,
                () -> EventParser.parse(VALID.replace("\"payload\": {\"xp\": 250}", "\"payload\": null")));
    }
}
