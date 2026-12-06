package ar.edu.utn.frc.tup.p4.progress;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptReversalDetailResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.CourseAttemptResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptReversalStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Pruebas de contrato de serializacion JSON wire format para {@link CourseAttemptResponse}.
 * Verifica que todos los campos requeridos se expongan exactamente en snake_case.
 */
@DisplayName("CourseAttemptResponse JSON Serialization Contract Tests")
class CourseAttemptResponseSerializationTest {

    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
    }

    @Test
    @DisplayName("Serializa CourseAttemptResponse con campos snake_case")
    void serializesCourseAttemptResponseInSnakeCase() throws Exception {
        UUID attemptId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID studentId = UUID.fromString("22222222-2222-2222-2222-222222222222");
        UUID courseId = UUID.fromString("33333333-3333-3333-3333-333333333333");
        UUID challengeId = UUID.fromString("44444444-4444-4444-4444-444444444444");
        LocalDateTime startedAt = LocalDateTime.parse("2026-10-09T01:00:00");
        LocalDateTime completedAt = LocalDateTime.parse("2026-10-09T01:30:00");
        LocalDateTime submittedAt = LocalDateTime.parse("2026-10-09T01:29:50");

        CourseAttemptResponse response = new CourseAttemptResponse(
                attemptId,
                studentId,
                courseId,
                challengeId,
                2,
                AttemptStatus.COMPLETED,
                startedAt,
                submittedAt,
                completedAt,
                30L,
                new BigDecimal("90.00"),
                new BigDecimal("81.00"),
                AcademicResultStatus.PASSED,
                true,
                null,
                null);

        String json = objectMapper.writeValueAsString(response);
        JsonNode tree = objectMapper.readTree(json);

        assertThat(tree.has("attempt_id")).isTrue();
        assertThat(tree.get("attempt_id").asText()).isEqualTo(attemptId.toString());
        assertThat(tree.has("student_id")).isTrue();
        assertThat(tree.get("student_id").asText()).isEqualTo(studentId.toString());
        assertThat(tree.has("course_id")).isTrue();
        assertThat(tree.get("course_id").asText()).isEqualTo(courseId.toString());
        assertThat(tree.has("challenge_id")).isTrue();
        assertThat(tree.get("challenge_id").asText()).isEqualTo(challengeId.toString());
        assertThat(tree.has("attempt_number")).isTrue();
        assertThat(tree.get("attempt_number").asInt()).isEqualTo(2);
        assertThat(tree.has("status")).isTrue();
        assertThat(tree.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(tree.has("started_at")).isTrue();
        assertThat(tree.has("submitted_at")).isTrue();
        assertThat(tree.has("completed_at")).isTrue();
        assertThat(tree.has("duration_minutes")).isTrue();
        assertThat(tree.get("duration_minutes").asLong()).isEqualTo(30L);
        assertThat(tree.has("score")).isTrue();
        assertThat(tree.get("score").asDouble()).isEqualTo(90.00);
        assertThat(tree.has("effective_score")).isTrue();
        assertThat(tree.get("effective_score").asDouble()).isEqualTo(81.00);
        assertThat(tree.has("verdict")).isTrue();
        assertThat(tree.get("verdict").asText()).isEqualTo("PASSED");
        assertThat(tree.has("late")).isTrue();
        assertThat(tree.get("late").asBoolean()).isTrue();
        assertThat(tree.has("closure_reason")).isTrue();
        assertThat(tree.get("closure_reason").isNull()).isTrue();
        assertThat(tree.has("attempt_reversal")).isTrue();
        assertThat(tree.get("attempt_reversal").isNull()).isTrue();
    }

    @Test
    @DisplayName("Serializa CourseAttemptResponse con attempt_reversal poblado en snake_case")
    void serializesCourseAttemptResponseWithReversal() throws Exception {
        UUID attemptId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID studentId = UUID.fromString("22222222-2222-2222-2222-222222222222");
        UUID courseId = UUID.fromString("33333333-3333-3333-3333-333333333333");
        UUID challengeId = UUID.fromString("44444444-4444-4444-4444-444444444444");
        UUID eventId = UUID.fromString("55555555-5555-5555-5555-555555555555");
        UUID closureEventId = UUID.fromString("66666666-6666-6666-6666-666666666666");
        UUID professorId = UUID.fromString("77777777-7777-7777-7777-777777777777");
        Instant requestedAt = Instant.parse("2026-10-27T10:00:00Z");

        AttemptReversalDetailResponse reversal = new AttemptReversalDetailResponse(
                eventId,
                closureEventId,
                "Duplicated grade entry",
                professorId,
                "PROFESSOR",
                requestedAt,
                AttemptReversalStatus.PENDING,
                null,
                null,
                null);

        CourseAttemptResponse response = new CourseAttemptResponse(
                attemptId,
                studentId,
                courseId,
                challengeId,
                1,
                AttemptStatus.COMPLETED,
                LocalDateTime.parse("2026-10-09T01:00:00"),
                LocalDateTime.parse("2026-10-09T01:29:50"),
                LocalDateTime.parse("2026-10-09T01:30:00"),
                30L,
                new BigDecimal("80.00"),
                new BigDecimal("80.00"),
                AcademicResultStatus.PASSED,
                false,
                null,
                reversal);

        String json = objectMapper.writeValueAsString(response);
        JsonNode tree = objectMapper.readTree(json);

        assertThat(tree.has("attempt_reversal")).isTrue();
        JsonNode reversalNode = tree.get("attempt_reversal");
        assertThat(reversalNode.get("event_id").asText()).isEqualTo(eventId.toString());
        assertThat(reversalNode.get("closure_event_id").asText()).isEqualTo(closureEventId.toString());
        assertThat(reversalNode.get("reason").asText()).isEqualTo("Duplicated grade entry");
        assertThat(reversalNode.get("requested_by").asText()).isEqualTo(professorId.toString());
        assertThat(reversalNode.get("requested_by_role").asText()).isEqualTo("PROFESSOR");
        assertThat(reversalNode.get("status").asText()).isEqualTo("PENDING");
    }

    @Test
    @DisplayName("Deserializa JSON en snake_case a CourseAttemptResponse correctamente")
    void deserializesSnakeCaseJsonToCourseAttemptResponse() throws Exception {
        String json = """
                {
                  "attempt_id": "11111111-1111-1111-1111-111111111111",
                  "student_id": "22222222-2222-2222-2222-222222222222",
                  "course_id": "33333333-3333-3333-3333-333333333333",
                  "challenge_id": "44444444-4444-4444-4444-444444444444",
                  "attempt_number": 1,
                  "status": "COMPLETED",
                  "started_at": "2026-10-09T01:00:00",
                  "submitted_at": "2026-10-09T01:29:50",
                  "completed_at": "2026-10-09T01:30:00",
                  "duration_minutes": 30,
                  "score": 100.00,
                  "effective_score": 100.00,
                  "verdict": "PASSED",
                  "late": false,
                  "closure_reason": null,
                  "attempt_reversal": {
                    "event_id": "55555555-5555-5555-5555-555555555555",
                    "closure_event_id": "66666666-6666-6666-6666-666666666666",
                    "reason": "Test reason",
                    "requested_by": "77777777-7777-7777-7777-777777777777",
                    "requested_by_role": "ADMIN",
                    "requested_at": "2026-10-27T10:00:00Z",
                    "status": "APPLIED",
                    "rejection_reason": null,
                    "response_event_id": null,
                    "resolved_at": null
                  }
                }
                """;

        CourseAttemptResponse response = objectMapper.readValue(json, CourseAttemptResponse.class);

        assertThat(response.attemptId()).isEqualTo(UUID.fromString("11111111-1111-1111-1111-111111111111"));
        assertThat(response.studentId()).isEqualTo(UUID.fromString("22222222-2222-2222-2222-222222222222"));
        assertThat(response.courseId()).isEqualTo(UUID.fromString("33333333-3333-3333-3333-333333333333"));
        assertThat(response.challengeId()).isEqualTo(UUID.fromString("44444444-4444-4444-4444-444444444444"));
        assertThat(response.attemptNumber()).isEqualTo(1);
        assertThat(response.status()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(response.durationMinutes()).isEqualTo(30L);
        assertThat(response.score()).isEqualByComparingTo("100.00");
        assertThat(response.effectiveScore()).isEqualByComparingTo("100.00");
        assertThat(response.verdict()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(response.late()).isFalse();
        assertThat(response.closureReason()).isNull();
        assertThat(response.attemptReversal()).isNotNull();
        assertThat(response.attemptReversal().status()).isEqualTo(AttemptReversalStatus.APPLIED);
        assertThat(response.attemptReversal().reason()).isEqualTo("Test reason");
    }
}
