package com.utn.socialnotifications.shared.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EventEnvelopeTest {

    private final ObjectMapper objectMapper = new ObjectMapper()
            .findAndRegisterModules()
            .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);

    @Test
    void payloadWithoutEventVersionHasNullVersion() throws Exception {
        String json = """
                {
                  "event_id": "123e4567-e89b-12d3-a456-426614174000",
                  "event_type": "BONUS_REWARDED",
                  "timestamp": "2026-09-19T23:53:00Z",
                  "producer": "tema-01-payments",
                  "payload": {}
                }
                """;
        EventEnvelope<?> envelope = objectMapper.readValue(json, EventEnvelope.class);
        assertNull(envelope.eventVersion());
    }

    @Test
    void explicitEventVersionIsPreserved() throws Exception {
        String json = """
                {
                  "event_id": "123e4567-e89b-12d3-a456-426614174000",
                  "event_type": "BONUS_REWARDED",
                  "event_version": 2,
                  "timestamp": "2026-09-19T23:53:00Z",
                  "producer": "tema-01-payments",
                  "payload": {}
                }
                """;
        EventEnvelope<?> envelope = objectMapper.readValue(json, EventEnvelope.class);
        assertEquals(2, envelope.eventVersion());
    }

    @Test
    void optionalOrganizationIdIsPreservedAndHistoricalEnvelopeLeavesItNull() throws Exception {
        UUID organizationId = UUID.randomUUID();
        String scopedJson = """
                {
                  "event_id": "123e4567-e89b-12d3-a456-426614174000",
                  "event_type": "BONUS_REWARDED",
                  "event_version": 1,
                  "timestamp": "2026-09-19T23:53:00Z",
                  "producer": "tema-01-payments",
                  "organization_id": "%s",
                  "payload": {}
                }
                """.formatted(organizationId);

        EventEnvelope<?> scoped = objectMapper.readValue(scopedJson, EventEnvelope.class);
        EventEnvelope<?> historical = objectMapper.readValue("""
                {"event_id":"123e4567-e89b-12d3-a456-426614174000","event_type":"BONUS_REWARDED","payload":{}}
                """, EventEnvelope.class);

        assertEquals(organizationId, scoped.organizationId());
        assertNull(historical.organizationId());
    }

    @Test
    void unknownFieldsAreIgnored() throws Exception {
        String json = """
                {
                  "event_id": "123e4567-e89b-12d3-a456-426614174000",
                  "event_type": "BONUS_REWARDED",
                  "event_version": 1,
                  "timestamp": "2026-09-19T23:53:00Z",
                  "producer": "tema-01-payments",
                  "payload": {},
                  "futureField": "not-a-problem"
                }
                """;
        EventEnvelope<?> envelope = objectMapper.readValue(json, EventEnvelope.class);
        assertEquals("tema-01-payments", envelope.producer());
    }

    @Test
    void createUsesCurrentVersion() {
        EventEnvelope<Map<String, String>> envelope = EventEnvelope.create(
                "BONUS_REWARDED", "tema-01-payments", Map.of("amount", "100"));
        assertEquals(1, envelope.eventVersion());
        assertEquals(Instant.now().getEpochSecond(), envelope.timestamp().getEpochSecond());
    }
}
