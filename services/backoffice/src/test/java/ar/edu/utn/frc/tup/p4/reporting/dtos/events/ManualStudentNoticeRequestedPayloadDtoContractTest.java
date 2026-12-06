package ar.edu.utn.frc.tup.p4.reporting.dtos.events;

import ar.edu.utn.frc.tup.p4.reporting.dtos.notices.ManualNoticeRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.notices.ManualNoticeResultDto;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract tests asserting snake_case serialized names for notice DTOs.
 */
@Tag("unit")
@DisplayName("Manual notice DTO contract tests")
class ManualStudentNoticeRequestedPayloadDtoContractTest {

    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        objectMapper.registerModule(new JavaTimeModule());
    }

    @Test
    @DisplayName("ManualStudentNoticeRequestedPayloadDto serializes fields in snake_case")
    void serialize_payloadDto_declaresSnakeCaseNames() throws Exception {
        // GIVEN
        UUID noticeId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        ManualStudentNoticeRequestedPayloadDto payload = ManualStudentNoticeRequestedPayloadDto.builder()
                .noticeId(noticeId)
                .courseCohortId("COH-2026")
                .courseId("COH-2026")
                .studentId(studentId)
                .reason("Test reason")
                .sentBy("prof-1")
                .source("backoffice-service")
                .build();

        // WHEN
        String json = objectMapper.writeValueAsString(payload);
        JsonNode node = objectMapper.readTree(json);

        // THEN
        assertEquals(noticeId.toString(), node.get("notice_id").asText());
        assertEquals("COH-2026", node.get("course_cohort_id").asText());
        assertEquals("COH-2026", node.get("course_id").asText());
        assertEquals(studentId.toString(), node.get("student_id").asText());
        assertEquals("Test reason", node.get("reason").asText());
        assertEquals("prof-1", node.get("sent_by").asText());
        assertEquals("backoffice-service", node.get("source").asText());
    }

    @Test
    @DisplayName("ManualNoticeRequestDto serializes fields in snake_case")
    void serialize_requestDto_declaresSnakeCaseNames() throws Exception {
        // GIVEN
        UUID studentId = UUID.randomUUID();
        ManualNoticeRequestDto request = ManualNoticeRequestDto.builder()
                .courseId("COH-2026")
                .studentId(studentId)
                .reason("Practical support")
                .build();

        // WHEN
        String json = objectMapper.writeValueAsString(request);
        JsonNode node = objectMapper.readTree(json);

        // THEN
        assertEquals("COH-2026", node.get("course_id").asText());
        assertEquals(studentId.toString(), node.get("student_id").asText());
        assertEquals("Practical support", node.get("reason").asText());
    }

    @Test
    @DisplayName("ManualNoticeResultDto serializes fields in snake_case")
    void serialize_resultDto_declaresSnakeCaseNames() throws Exception {
        // GIVEN
        UUID noticeId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.of(2026, 10, 16, 20, 0, 0, 0, ZoneOffset.UTC);
        ManualNoticeResultDto result = ManualNoticeResultDto.builder()
                .noticeId(noticeId)
                .createdAt(now)
                .replayed(false)
                .build();

        // WHEN
        String json = objectMapper.writeValueAsString(result);
        JsonNode node = objectMapper.readTree(json);

        // THEN
        assertEquals(noticeId.toString(), node.get("notice_id").asText());
        assertTrue(node.has("created_at"));
        assertFalse(node.get("replayed").asBoolean());
    }
}
