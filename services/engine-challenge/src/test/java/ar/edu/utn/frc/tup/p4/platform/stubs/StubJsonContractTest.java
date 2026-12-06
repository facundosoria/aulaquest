package ar.edu.utn.frc.tup.p4.platform.stubs;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapEligibilityResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapIneligibilityReason;
import ar.edu.utn.frc.tup.p4.platform.stubs.dto.AttemptOpeningAuthorizationResponse;
import ar.edu.utn.frc.tup.p4.platform.stubs.dto.AttemptOpeningRequest;
import ar.edu.utn.frc.tup.p4.platform.stubs.dto.CallbackTriggerRequest;
import ar.edu.utn.frc.tup.p4.platform.stubs.dto.CorrectionRequest;
import ar.edu.utn.frc.tup.p4.platform.stubs.dto.CorrectionResultRequest;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class StubJsonContractTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void correctionRequestUsesSnakeCaseOnReadAndWrite() throws Exception {
        UUID attemptId = UUID.randomUUID();
        String json = """
                {
                  "intento_id": "%s",
                  "tipo": "PRACTICAL",
                  "contenido_referencia": "answer-1",
                  "clave_idempotencia": "key-1"
                }
                """.formatted(attemptId);

        CorrectionRequest request =
                objectMapper.readValue(json, CorrectionRequest.class);
        String serialized = objectMapper.writeValueAsString(request);

        assertThat(request.attemptId()).isEqualTo(attemptId);
        assertThat(serialized).contains("\"intento_id\"");
        assertThat(serialized).contains("\"contenido_referencia\"");
        assertThat(serialized).contains("\"clave_idempotencia\"");
    }

    @Test
    void callbackTriggerKeepsNotaWireName() throws Exception {
        String json = """
                {
                  "nota": 72.0,
                  "score_uso_ia": null
                }
                """;

        CallbackTriggerRequest trigger = objectMapper.readValue(json, CallbackTriggerRequest.class);
        String serialized = objectMapper.writeValueAsString(trigger);

        assertThat(trigger.score()).isEqualByComparingTo(new BigDecimal("72.0"));
        assertThat(serialized).contains("\"nota\"");
        assertThat(serialized).doesNotContain("\"score\":");
    }

    @Test
    void correctionResultKeepsNotaWireName() throws Exception {
        OffsetDateTime evaluatedAt = OffsetDateTime.parse("2026-09-20T12:00:00Z");
        String json = """
                {
                  "nota": 72.0,
                  "score_uso_ia": 0.2,
                  "clave_idempotencia": "key-1",
                  "evaluado_en": "2026-09-20T12:00:00Z"
                }
                """;

        CorrectionResultRequest result = objectMapper.readValue(json, CorrectionResultRequest.class);
        String serialized = objectMapper.writeValueAsString(result);

        assertThat(result.score()).isEqualByComparingTo(new BigDecimal("72.0"));
        assertThat(result.evaluatedAt()).isEqualTo(evaluatedAt);
        assertThat(serialized).contains("\"nota\"");
        assertThat(serialized).doesNotContain("\"score\":");
    }

    @Test
    void correctionResultCarriesRewardsAndComplexityWhenPresent() throws Exception {
        OffsetDateTime evaluatedAt = OffsetDateTime.parse("2026-09-20T12:00:00Z");
        CorrectionResultRequest full = new CorrectionResultRequest(
                new BigDecimal("72.0"), new BigDecimal("0.2"), "key-1", evaluatedAt,
                new BigDecimal("10.0"), 50, "SHIELD", "HIGH");
        CorrectionResultRequest withoutComplexity = new CorrectionResultRequest(
                new BigDecimal("72.0"), null, "key-1", evaluatedAt,
                new BigDecimal("10.0"), 50, "SHIELD");
        CorrectionResultRequest withoutRewards = new CorrectionResultRequest(
                new BigDecimal("72.0"), null, "key-1", evaluatedAt);

        String serialized = objectMapper.writeValueAsString(full);
        String legacy = objectMapper.writeValueAsString(withoutRewards);

        assertThat(serialized)
                .contains("\"coins\":10.0")
                .contains("\"experience\":50")
                .contains("\"used_items\":\"SHIELD\"")
                .contains("\"complejidad\":\"HIGH\"");
        assertThat(withoutComplexity.complexity()).isNull();
        assertThat(withoutRewards.coins()).isNull();
        assertThat(withoutRewards.experience()).isNull();
        assertThat(withoutRewards.usedItems()).isNull();
        assertThat(legacy).contains("\"used_items\":null");
    }

    @Test
    void roadmapRequestUsesSnakeCaseOnReadAndWrite() throws Exception {
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        String json = """
                {
                  "alumno_id": "%s",
                  "desafio_id": "%s",
                  "curso_id": "%s"
                }
                """.formatted(studentId, challengeId, courseId);

        AttemptOpeningRequest request = objectMapper.readValue(json, AttemptOpeningRequest.class);
        String serialized = objectMapper.writeValueAsString(request);

        assertThat(request.alumnoId()).isEqualTo(studentId);
        assertThat(serialized).contains("\"alumno_id\"");
        assertThat(serialized).contains("\"desafio_id\"");
        assertThat(serialized).contains("\"curso_id\"");
    }

    @Test
    void roadmapAuthorizationContractUsesRequiredSnakeCaseFields() throws Exception {
        UUID authorizationId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        OffsetDateTime expiresAt = OffsetDateTime.now().plusMinutes(15);
        String json = """
                {
                  "autorizacion_id": "%s",
                  "alumno_id": "%s",
                  "desafio_id": "%s",
                  "emitida_en": "2026-09-20T12:00:00Z",
                  "expira_en": "%s",
                  "firma": "signature"
                }
                """.formatted(authorizationId, studentId, challengeId, expiresAt);

        AttemptOpeningRequest request = new AttemptOpeningRequest(studentId, challengeId, courseId);
        AttemptOpeningAuthorizationResponse response =
                objectMapper.readValue(json, AttemptOpeningAuthorizationResponse.class);
        String serialized = objectMapper.writeValueAsString(request);

        assertThat(response.autorizacionId()).isEqualTo(authorizationId);
        assertThat(response.alumnoId()).isEqualTo(studentId);
        assertThat(response.desafioId()).isEqualTo(challengeId);
        assertThat(serialized).contains("\"alumno_id\"");
        assertThat(serialized).contains("\"desafio_id\"");
        assertThat(serialized).contains("\"curso_id\"");
        assertThat(serialized).doesNotContain("attemptNumber");
    }

    @Test
    void roadmapEligibilityResponseSerializesAndDeserializes() throws Exception {
        String positiveJson = """
                {
                  "eligible": true,
                  "reason": null
                }
                """;
        RoadmapEligibilityResponse positive = objectMapper.readValue(
                positiveJson, RoadmapEligibilityResponse.class);
        assertThat(positive.eligible()).isTrue();
        assertThat(positive.reason()).isNull();
        assertThat(positive.aiAllowed()).isNull();
        assertThat(positive.ineligibilityReason()).isNull();

        String negativeJson = """
                {
                  "eligible": false,
                  "reason": "prerequisite_pending"
                }
                """;
        RoadmapEligibilityResponse negative = objectMapper.readValue(
                negativeJson, RoadmapEligibilityResponse.class);
        assertThat(negative.eligible()).isFalse();
        assertThat(negative.reason()).isEqualTo("prerequisite_pending");
        assertThat(negative.ineligibilityReason()).isEqualTo(RoadmapIneligibilityReason.PREREQUISITE_PENDING);

        String serializedPositive = objectMapper.writeValueAsString(positive);
        assertThat(serializedPositive).contains("\"eligible\":true");

        String serializedNegative = objectMapper.writeValueAsString(negative);
        assertThat(serializedNegative).contains("\"eligible\":false");
        assertThat(serializedNegative).contains("\"reason\":\"prerequisite_pending\"");
    }

    @Test
    void roadmapEligibilityReadsAiPolicyUsingSnakeCaseWireName() throws Exception {
        RoadmapEligibilityResponse response = objectMapper.readValue("""
                {"eligible":true,"reason":null,"ai_allowed":false}
                """, RoadmapEligibilityResponse.class);

        assertThat(response.aiAllowed()).isFalse();
        assertThat(objectMapper.writeValueAsString(response)).contains("\"ai_allowed\":false");
    }
}
