package com.utn.socialnotifications.shared.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import org.junit.jupiter.api.Test;

class ChallengeCompletedPayloadTest {

    private final ObjectMapper objectMapper = new ObjectMapper()
            .findAndRegisterModules()
            .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);

    @Test
    void deserializesTheMotorV8Payload() throws Exception {
        String json = """
                {
                  "id_user": "44444444-4444-4444-4444-444444444444",
                  "challenge_id": "11111111-1111-1111-1111-111111111111",
                  "result": { "score": 85, "attempt_number": 1, "status": "APPROVED" }
                }
                """;
        ChallengeCompletedPayload payload = objectMapper.readValue(json, ChallengeCompletedPayload.class);
        assertEquals("44444444-4444-4444-4444-444444444444", payload.idUser());
        assertEquals("11111111-1111-1111-1111-111111111111", payload.challengeId());
        assertEquals(85, payload.result().score());
        assertEquals(1, payload.result().attemptNumber());
    }

    @Test
    void minimalConstructorLeavesTheResultEmpty() {
        ChallengeCompletedPayload payload = new ChallengeCompletedPayload(
                "44444444-4444-4444-4444-444444444444", "ch-50");
        assertEquals("44444444-4444-4444-4444-444444444444", payload.idUser());
        assertEquals("ch-50", payload.challengeId());
        assertNull(payload.result());
    }

    @Test
    void rejectsThePreviousStudentIdAndCamelCaseNames() throws Exception {
        String json = """
                {"student_id":"student-1","idUser":"camel-user","challengeId":"ch-1","score":85}
                """;
        ChallengeCompletedPayload payload = objectMapper.readValue(json, ChallengeCompletedPayload.class);
        assertNull(payload.idUser());
        assertNull(payload.challengeId());
        assertNull(payload.result());
    }

    @Test
    void serializationUsesTheV8WireNames() throws Exception {
        ChallengeCompletedPayload payload = new ChallengeCompletedPayload("student-1", "ch-1", 80, 1);
        JsonNode json = objectMapper.readTree(objectMapper.writeValueAsString(payload));
        assertEquals("student-1", json.get("id_user").asText());
        assertEquals("ch-1", json.get("challenge_id").asText());
        assertEquals(80, json.get("result").get("score").asInt());
        assertEquals(1, json.get("result").get("attempt_number").asInt());
        assertTrue(json.path("student_id").isMissingNode());
        assertTrue(json.path("language").isMissingNode());
    }
}
