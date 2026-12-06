package com.utn.tpi.roadmap.events;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Deserialización de {@link ChallengeClosurePayload} contra los dos
 * ejemplos literales de {@code docs/contracts/motor-desafios-evento-cierre.md}
 * en el wire snake_case de contratos-kafka v8.
 */
class ChallengeClosurePayloadTest {

    /** Mapper simple: la tolerancia estricta de timestamps se prueba en {@code RoadmapEventListener}. */
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String COMPLETED_JSON = """
            {
              "event_id": "7a3e813f-b88c-4cf2-9e8a-0d8591ef528c",
              "event_type": "CHALLENGE_COMPLETED",
              "event_version": 1,
              "timestamp": "2026-09-27T15:30:00Z",
              "producer": "tema-03-challenges-service",
              "payload": {
                "resources": {
                  "coins": 100.00,
                  "xp": 250,
                  "add_live": false,
                  "subtract_live": false,
                  "active_item": ["b1c2d3e4-0000-4000-8000-000000000001"]
                },
                "id_user": "09819779-7a70-424a-bb10-91a5e117498c",
                "id_course": "34f19b88-1065-4f46-813c-74cf47113115",
                "id_node": "5d2a7c10-3e4f-4a5b-9c6d-7e8f90a1b2c3",
                "id_attempt": "e1582fc8-12c8-4770-bc56-02f4a13d7821",
                "challenge_id": "6f70dc0d-e25f-4053-9387-e07085ea38a3",
                "challenge_version": 2,
                "challenge_type": "NORMAL",
                "content_type": "PRACTICAL",
                "difficulty": "MEDIUM",
                "mandatory": true,
                "performed_by_user_id": "09819779-7a70-424a-bb10-91a5e117498c",
                "performed_by_role": "STUDENT",
                "result": {
                  "status": "APPROVED",
                  "score": 86,
                  "completed_at": "2026-09-27T15:29:58Z",
                  "late": false,
                  "attempt_number": 1,
                  "resolution_time": 1420.0,
                  "started_at": "2026-09-27T14:55:10Z",
                  "submitted_at": "2026-09-27T15:18:50Z",
                  "approval_threshold": 60,
                  "max_attempts": 3,
                  "last_attempt": false,
                  "closure_reason": null,
                  "closure_detail": null
                }
              }
            }
            """;

    private static final String ABORTED_JSON = """
            {
              "event_id": "3c98863f-67db-45f8-8bb8-f58c704e9c71",
              "event_type": "CHALLENGE_ABORTED",
              "event_version": 1,
              "timestamp": "2026-09-27T16:05:00Z",
              "producer": "tema-03-challenges-service",
              "payload": {
                "resources": {
                  "coins": 0.00,
                  "xp": 0,
                  "add_live": false,
                  "subtract_live": false,
                  "active_item": []
                },
                "id_user": "09819779-7a70-424a-bb10-91a5e117498c",
                "id_course": "34f19b88-1065-4f46-813c-74cf47113115",
                "id_node": "5d2a7c10-3e4f-4a5b-9c6d-7e8f90a1b2c3",
                "id_attempt": "a4b5c6d7-1111-4222-8333-944455556666",
                "challenge_id": "6f70dc0d-e25f-4053-9387-e07085ea38a3",
                "challenge_version": 2,
                "challenge_type": "NORMAL",
                "content_type": "THEORETICAL",
                "difficulty": "BASIC",
                "mandatory": false,
                "performed_by_user_id": "c0ffee00-aaaa-4bbb-8ccc-ddddeeeeffff",
                "performed_by_role": "PROFESSOR",
                "result": {
                  "status": null,
                  "score": null,
                  "completed_at": "2026-09-27T16:04:59Z",
                  "late": false,
                  "attempt_number": 2,
                  "resolution_time": null,
                  "started_at": "2026-09-27T15:50:00Z",
                  "submitted_at": null,
                  "approval_threshold": 60,
                  "max_attempts": 3,
                  "last_attempt": false,
                  "closure_reason": "CANCELLED",
                  "closure_detail": "Consigna publicada con un error"
                }
              }
            }
            """;

    private ChallengeClosurePayload payloadOf(String envelopeJson) {
        JsonNode payload = EventParser.parse(envelopeJson).payload();
        return MAPPER.convertValue(payload, ChallengeClosurePayload.class);
    }

    @Test
    void bonusesAreReadAsAPartOfTheTotalAndSummed() {
        String withBonuses = COMPLETED_JSON.replace("\"active_item\": [\"b1c2d3e4-0000-4000-8000-000000000001\"]",
                "\"active_item\": [], \"bonuses\": [{\"type\": \"DAILY_GOAL\", \"coins\": 114.0, \"xp\": 1},"
                        + " {\"type\": \"DAILY_GOAL\", \"coins\": 0, \"xp\": 2}, {\"type\": \"X\", \"xp\": -9}]");

        ChallengeClosurePayload payload = payloadOf(withBonuses);

        assertEquals(3, payload.resources().bonuses().size());
        assertEquals("DAILY_GOAL", payload.resources().bonuses().get(0).type());
        assertEquals(3L, payload.resources().bonusXp(), "negative amounts do not count");
        assertEquals(250L, payload.resources().xp(), "the total does not change");
        assertFalse(payload.allUnknownFieldNames().contains("bonuses"));
    }

    @Test
    void aClosureWithoutBonusesHasNone() {
        ChallengeClosurePayload payload = payloadOf(COMPLETED_JSON);

        assertNull(payload.resources().bonuses());
        assertEquals(0L, payload.resources().bonusXp());
    }

    @Test
    void completedExampleMapsEveryField() {
        ChallengeClosurePayload payload = payloadOf(COMPLETED_JSON);

        assertTrue(payload.isComplete());
        assertEquals(UUID.fromString("09819779-7a70-424a-bb10-91a5e117498c"), payload.userId());
        assertEquals(UUID.fromString("5d2a7c10-3e4f-4a5b-9c6d-7e8f90a1b2c3"), payload.nodeId());
        assertEquals(ChallengeType.NORMAL, payload.challengeType());
        assertEquals(MotorChallengeType.PRACTICAL, payload.contentType());
        assertEquals(PerformedByRole.STUDENT, payload.performedByRole());
        assertEquals(250L, payload.resources().xp());
        assertFalse(payload.resources().addLive());
        assertFalse(payload.resources().subtractLive());
        assertEquals(AttemptStatus.APPROVED, payload.result().status());
        assertEquals(1, payload.result().attemptNumber());
        assertNull(payload.result().closureReason());
    }

    @Test
    void abortedExampleHasNullStatusAndClosureReason() {
        ChallengeClosurePayload payload = payloadOf(ABORTED_JSON);

        assertTrue(payload.isComplete());
        assertNull(payload.result().status());
        assertNull(payload.result().score());
        assertEquals(AbortReason.CANCELLED, payload.result().closureReason());
        assertEquals("Consigna publicada con un error", payload.result().closureDetail());
        assertEquals(PerformedByRole.PROFESSOR, payload.performedByRole());
    }

    @Test
    void nullNodeIdAndAttemptNumberAreToleratedAsNullable() {
        String json = COMPLETED_JSON
                .replace("\"id_node\": \"5d2a7c10-3e4f-4a5b-9c6d-7e8f90a1b2c3\",", "\"id_node\": null,")
                .replace("\"attempt_number\": 1,", "\"attempt_number\": null,");

        ChallengeClosurePayload payload = payloadOf(json);

        assertTrue(payload.isComplete());
        assertNull(payload.nodeId());
        assertNull(payload.result().attemptNumber());
    }

    @Test
    void unknownFieldsAreCapturedAtEveryLevel() {
        String json = COMPLETED_JSON
                .replace("\"mandatory\": true,", "\"mandatory\": true, \"future_field\": \"x\",")
                .replace("\"coins\": 100.00,", "\"coins\": 100.00, \"future_resource\": 1,")
                .replace("\"score\": 86,", "\"score\": 86, \"future_result\": true,");

        ChallengeClosurePayload payload = payloadOf(json);

        assertTrue(payload.allUnknownFieldNames().containsAll(
                java.util.List.of("future_field", "future_resource", "future_result")));
    }

    @Test
    void snakeCaseNamesSurviveAGlobalCamelCaseStrategy() {
        // Aunque un mapper global use lowerCamelCase, los @JsonProperty snake_case explícitos deben ganarle.
        ObjectMapper camelMapper = new ObjectMapper()
                .setPropertyNamingStrategy(PropertyNamingStrategies.LOWER_CAMEL_CASE);

        ChallengeClosurePayload payload = camelMapper.convertValue(
                EventParser.parse(COMPLETED_JSON).payload(), ChallengeClosurePayload.class);

        assertTrue(payload.isComplete());
        assertEquals(UUID.fromString("e1582fc8-12c8-4770-bc56-02f4a13d7821"), payload.attemptId());
        assertEquals(60, payload.result().approvalThreshold());
        assertTrue(payload.allUnknownFieldNames().isEmpty());
    }

    @Test
    void camelCaseNamesAreNoLongerRead() {
        // Sin alias: las dos formas no conviven (contratos-kafka v8, tpi-roadmap#185).
        String json = COMPLETED_JSON
                .replace("\"id_user\"", "\"userId\"")
                .replace("\"id_course\"", "\"courseId\"")
                .replace("\"challenge_id\"", "\"challengeId\"")
                .replace("\"completed_at\"", "\"completedAt\"");

        ChallengeClosurePayload payload = payloadOf(json);

        assertFalse(payload.isComplete());
        assertNull(payload.userId());
        assertNull(payload.result().completedAt());
        assertTrue(payload.allUnknownFieldNames().containsAll(
                java.util.List.of("userId", "courseId", "challengeId", "completedAt")));
    }
}
