package ar.edu.utn.frc.tup.p4.reporting.dtos.export;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
@DisplayName("Unit tests for ExportReadyEventPayload wire contract")
class ExportReadyEventPayloadTest {

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @Test
    @DisplayName("Serialization matches contratos-kafka v8 §4.3.A specification")
    void serialize_conformsToContratosKafkaV8() throws Exception {
        // GIVEN
        UUID exportId = UUID.randomUUID();
        OffsetDateTime expiresAt = OffsetDateTime.of(2026, 10, 9, 14, 0, 0, 0, ZoneOffset.UTC);
        ExportReadyEventPayload payload = ExportReadyEventPayload.builder()
                .studentId("usr-req-123")
                .exportId(exportId)
                .requesterId("usr-req-123")
                .courseId("cs-algo-2026")
                .fileUrl("https://storage.tup.local/exports/report-20261008.csv")
                .exportType("CSV")
                .expiresAt(expiresAt)
                .build();

        // WHEN
        String json = objectMapper.writeValueAsString(payload);
        JsonNode node = objectMapper.readTree(json);

        // THEN - Contratos-kafka v8 §4.3.A requirements
        assertTrue(node.hasNonNull("student_id"), "Must include student_id for in-app notifications");
        assertEquals("usr-req-123", node.get("student_id").asText());
        assertTrue(node.hasNonNull("file_url"), "Must include file_url");
        assertEquals("https://storage.tup.local/exports/report-20261008.csv", node.get("file_url").asText());
        assertTrue(node.hasNonNull("export_type"), "Must include export_type");
        assertEquals("CSV", node.get("export_type").asText());
        assertEquals(exportId.toString(), node.get("export_id").asText());
        assertEquals("usr-req-123", node.get("requester_id").asText());
        assertEquals("cs-algo-2026", node.get("course_id").asText());
    }
}
