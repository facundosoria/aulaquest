package ar.edu.utn.frc.tup.p4.reporting.dtos.events;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@Tag("unit")
@DisplayName("Unit tests for ChallengeCompletedPayload deserialization")
class ChallengeCompletedPayloadTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("Deserialization supports standard contratos-kafka v8 §4.1 wire names (id_course, id_user, etc.)")
    void deserialize_conformsToContratosKafkaV8() throws Exception {
        // GIVEN: payload exactly matching contratos-kafka v8 §4.1 produced by T09/T03
        String json = """
                {
                  "id_attempt": "int-77412",
                  "challenge_id": "des-prog4-001",
                  "id_user": "alu-9843",
                  "id_course": "cur-2026-2w2",
                  "resources": { "xp": 100 },
                  "result": { "status": "APPROVED" }
                }
                """;

        // WHEN
        ChallengeCompletedPayload payload = objectMapper.readValue(json, ChallengeCompletedPayload.class);

        // THEN
        assertNotNull(payload);
        assertEquals("cur-2026-2w2", payload.courseId(), "courseId() must resolve id_course");
        assertEquals("alu-9843", payload.studentId(), "studentId() must resolve id_user");
    }
}
