package ar.edu.utn.frc.tup.p4.reporting.dtos.events;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
@DisplayName("Unit tests for StudentAtHighRiskEventPayload wire contract")
class StudentAtHighRiskEventPayloadTest {

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @Test
    @DisplayName("Serialization matches contratos-kafka v8 §4.3.A specification")
    void serialize_conformsToContratosKafkaV8() throws Exception {
        // GIVEN
        OffsetDateTime occurredAt = OffsetDateTime.of(2026, 10, 8, 12, 0, 0, 0, ZoneOffset.UTC);
        StudentAtHighRiskEventPayload payload = StudentAtHighRiskEventPayload.builder()
                .courseId("cs-algo-2026")
                .studentId("3fa85f64-5717-4562-b3fc-2c963f66afa6")
                .riskScore(0.87)
                .riskLevel("HIGH")
                .inactivityDays(14L)
                .failedAttemptsRate(0.87)
                .riskFactors(List.of("low_activity", "missed_deadlines"))
                .recommendedAction("Contactar al tutor académico de la comisión.")
                .occurredAt(occurredAt)
                .build();

        // WHEN
        String json = objectMapper.writeValueAsString(payload);
        JsonNode node = objectMapper.readTree(json);

        // THEN - Contratos-kafka v8 §4.3.A requirements
        assertEquals("3fa85f64-5717-4562-b3fc-2c963f66afa6", node.get("student_id").asText());
        assertEquals("cs-algo-2026", node.get("course_id").asText());
        assertTrue(node.hasNonNull("risk_score"), "Must include risk_score");
        assertEquals(0.87, node.get("risk_score").asDouble(), 0.001);
        assertEquals("HIGH", node.get("risk_level").asText());
        assertTrue(node.get("risk_factors").isArray(), "risk_factors must be a JSON array");
        assertEquals("Contactar al tutor académico de la comisión.", node.get("recommended_action").asText());
    }
}
