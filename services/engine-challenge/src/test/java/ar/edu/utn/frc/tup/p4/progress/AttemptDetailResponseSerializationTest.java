package ar.edu.utn.frc.tup.p4.progress;

import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptDetailResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptProvisioningPhase;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pruebas de contrato de serializacion JSON wire format para {@link AttemptDetailResponse} (G09-HU41).
 * Verifica que todos los campos requeridos se expongan exactamente en snake_case.
 */
@DisplayName("AttemptDetailResponse JSON Serialization Contract Tests")
class AttemptDetailResponseSerializationTest {

    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
    }

    @Test
    @DisplayName("Serializa AttemptDetailResponse con campos snake_case incluyendo effective_score")
    void serializesAttemptDetailResponseInSnakeCase() throws Exception {
        UUID id = UUID.fromString("11111111-1111-1111-1111-111111111111");
        LocalDateTime startedAt = LocalDateTime.parse("2026-10-09T01:00:00");
        LocalDateTime completedAt = LocalDateTime.parse("2026-10-09T01:30:00");
        LocalDateTime submittedAt = LocalDateTime.parse("2026-10-09T01:29:50");
        LocalDateTime evaluatedAt = LocalDateTime.parse("2026-10-09T01:31:00");

        AttemptDetailResponse response = new AttemptDetailResponse(
                id,
                2,
                ChallengeCategory.NORMAL,
                AttemptStatus.COMPLETED,
                startedAt,
                completedAt,
                submittedAt,
                30L,
                1790L,
                new BigDecimal("90.00"),
                new BigDecimal("81.00"),
                AcademicResultStatus.PASSED,
                evaluatedAt,
                true,
                null,
                null,
                null,
                null,
                null,
                null,
                null, AttemptProvisioningPhase.ACTIVE);

        String json = objectMapper.writeValueAsString(response);
        JsonNode tree = objectMapper.readTree(json);

        assertThat(tree.get("provisioning_phase").asText()).isEqualTo("ACTIVE");
        assertThat(tree.has("provisioningPhase")).isFalse();
        assertThat(tree.has("attempt_id")).isTrue();
        assertThat(tree.get("attempt_id").asText()).isEqualTo(id.toString());
        assertThat(tree.has("attempt_number")).isTrue();
        assertThat(tree.get("attempt_number").asInt()).isEqualTo(2);
        assertThat(tree.has("status")).isTrue();
        assertThat(tree.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(tree.has("started_at")).isTrue();
        assertThat(tree.has("completed_at")).isTrue();
        assertThat(tree.has("submitted_at")).isTrue();
        assertThat(tree.has("duration_minutes")).isTrue();
        assertThat(tree.get("duration_minutes").asLong()).isEqualTo(30L);
        assertThat(tree.has("resolution_duration_seconds")).isTrue();
        assertThat(tree.get("resolution_duration_seconds").asLong()).isEqualTo(1790L);
        assertThat(tree.has("category")).isTrue();
        assertThat(tree.get("category").asText()).isEqualTo("NORMAL");
        assertThat(tree.has("evaluated_at")).isTrue();
        assertThat(tree.get("evaluated_at").asText()).isEqualTo("2026-10-09T01:31:00");
        assertThat(tree.has("resolutionDurationSeconds")).isFalse();
        assertThat(tree.has("evaluatedAt")).isFalse();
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
        assertThat(tree.has("accounting_rejection")).isTrue();
        assertThat(tree.get("accounting_rejection").isNull()).isTrue();
        assertThat(tree.has("accounting_settlement")).isTrue();
        assertThat(tree.get("accounting_settlement").isNull()).isTrue();
        assertThat(tree.has("workspace_preparation_error")).isFalse();
        assertThat(tree.has("workspace_preparation_failed_at")).isFalse();
    }

    @Test
    @DisplayName("Deserializa JSON en snake_case a AttemptDetailResponse correctamente")
    void deserializesSnakeCaseJsonToAttemptDetailResponse() throws Exception {
        String json = """
                {
                  "attempt_id": "22222222-2222-2222-2222-222222222222",
                  "attempt_number": 3,
                  "status": "COMPLETED",
                  "started_at": "2026-10-09T02:00:00",
                  "completed_at": "2026-10-09T02:45:00",
                  "submitted_at": "2026-10-09T02:44:00",
                  "duration_minutes": 45,
                  "score": 100.00,
                  "effective_score": 80.00,
                  "verdict": "PASSED",
                  "late": false,
                  "closure_reason": null,
                  "accounting_rejection": null,
                  "accounting_settlement": {
                    "event_id": "33333333-3333-3333-3333-333333333333",
                    "closure_event_id": "44444444-4444-4444-4444-444444444444",
                    "received_at": "2026-10-09T02:46:00Z"
                  }
                }
                """;

        AttemptDetailResponse detail = objectMapper.readValue(json, AttemptDetailResponse.class);

        assertThat(detail.attemptId()).isEqualTo(UUID.fromString("22222222-2222-2222-2222-222222222222"));
        assertThat(detail.attemptNumber()).isEqualTo(3);
        assertThat(detail.status()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(detail.durationMinutes()).isEqualTo(45L);
        assertThat(detail.score()).isEqualByComparingTo("100.00");
        assertThat(detail.effectiveScore()).isEqualByComparingTo("80.00");
        assertThat(detail.verdict()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(detail.late()).isFalse();
        assertThat(detail.accountingSettlement().eventId())
                .isEqualTo(UUID.fromString("33333333-3333-3333-3333-333333333333"));
        assertThat(detail.accountingSettlement().closureEventId())
                .isEqualTo(UUID.fromString("44444444-4444-4444-4444-444444444444"));
        assertThat(detail.accountingSettlement().receivedAt().toString()).isEqualTo("2026-10-09T02:46:00Z");
    }
}
