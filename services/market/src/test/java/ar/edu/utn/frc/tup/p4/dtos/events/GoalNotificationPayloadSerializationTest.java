package ar.edu.utn.frc.tup.p4.dtos.events;

import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalCancelReason;
import ar.edu.utn.frc.tup.p4.models.enums.GoalCoinsOutcome;
import ar.edu.utn.frc.tup.p4.models.enums.GoalNotificationType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Serialization tests for all five collective goal notification event payloads
 * ensuring snake_case contracts, omitted null attributes, and ISO-8601 timestamps
 * (US-9479 T02 / Task-9560).
 */
class GoalNotificationPayloadSerializationTest {

    private final ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new JavaTimeModule());

    private static final UUID GOAL_REF = UUID.fromString("12345678-1234-1234-1234-123456789abc");
    private static final Instant CLOSES_AT = Instant.parse("2026-11-01T15:30:00Z");

    @Test
    @DisplayName("COLLECTIVE_GOAL_PUBLISHED: omits null coins_outcome and cancel_reason")
    void publishedPayloadSerializesProperly() throws Exception {
        GoalNotificationPayloadDto payload = GoalNotificationPayloadDto.builder()
                .goalId(GOAL_REF)
                .courseId("c-prog4-2026")
                .title("Meta Examen Parcial")
                .benefitType(GoalBenefitType.ITEM)
                .benefitTitle("Escudo Protector")
                .targetAmount(500L)
                .confirmedAmount(0L)
                .closesAt(CLOSES_AT)
                .professorId("prof-smith")
                .recipientUserIds(List.of("student-1", "student-2"))
                .build();

        EventEnvelope<GoalNotificationPayloadDto> envelope = EventEnvelope.of(
                GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED.name(),
                "market-service",
                payload,
                Instant.parse("2026-10-17T12:00:00Z")
        );

        String json = objectMapper.writeValueAsString(envelope);
        JsonNode root = objectMapper.readTree(json);

        assertThat(root.get("event_type").asText()).isEqualTo("COLLECTIVE_GOAL_PUBLISHED");
        assertThat(root.get("producer").asText()).isEqualTo("market-service");
        assertThat(root.get("event_version").asInt()).isEqualTo(1);
        assertThat(root.get("timestamp").asText()).isEqualTo("2026-10-17T12:00:00Z");

        JsonNode payloadNode = root.get("payload");
        assertThat(payloadNode.get("goal_id").asText()).isEqualTo(GOAL_REF.toString());
        assertThat(payloadNode.get("course_id").asText()).isEqualTo("c-prog4-2026");
        assertThat(payloadNode.get("title").asText()).isEqualTo("Meta Examen Parcial");
        assertThat(payloadNode.get("benefit_type").asText()).isEqualTo("ITEM");
        assertThat(payloadNode.get("benefit_title").asText()).isEqualTo("Escudo Protector");
        assertThat(payloadNode.get("target_amount").asLong()).isEqualTo(500L);
        assertThat(payloadNode.get("confirmed_amount").asLong()).isEqualTo(0L);
        assertThat(payloadNode.get("closes_at").asText()).isEqualTo("2026-11-01T15:30:00Z");
        assertThat(payloadNode.get("professor_id").asText()).isEqualTo("prof-smith");
        assertThat(payloadNode.get("recipient_user_ids")).extracting(JsonNode::asText)
                .containsExactly("student-1", "student-2");

        assertThat(payloadNode.has("coins_outcome")).isFalse();
        assertThat(payloadNode.has("cancel_reason")).isFalse();
    }

    @Test
    @DisplayName("COLLECTIVE_GOAL_CLOSING_SOON: omits null coins_outcome and cancel_reason")
    void closingSoonPayloadSerializesProperly() throws Exception {
        GoalNotificationPayloadDto payload = GoalNotificationPayloadDto.builder()
                .goalId(GOAL_REF)
                .courseId("c-prog4-2026")
                .title("Meta Examen Parcial")
                .benefitType(GoalBenefitType.ITEM)
                .benefitTitle("Escudo Protector")
                .targetAmount(500L)
                .confirmedAmount(450L)
                .closesAt(CLOSES_AT)
                .professorId("prof-smith")
                .recipientUserIds(List.of("student-1", "student-2"))
                .build();

        String json = objectMapper.writeValueAsString(payload);
        JsonNode root = objectMapper.readTree(json);

        assertThat(root.get("confirmed_amount").asLong()).isEqualTo(450L);
        assertThat(root.has("coins_outcome")).isFalse();
        assertThat(root.has("cancel_reason")).isFalse();
    }

    @Test
    @DisplayName("COLLECTIVE_GOAL_FUNDED: includes snapshot amounts and omits coins_outcome/cancel_reason")
    void fundedPayloadSerializesProperly() throws Exception {
        GoalNotificationPayloadDto payload = GoalNotificationPayloadDto.builder()
                .goalId(GOAL_REF)
                .courseId("c-prog4-2026")
                .title("Meta Beneficio Externo")
                .benefitType(GoalBenefitType.EXTERNAL)
                .benefitTitle("Puntos extra examen")
                .targetAmount(1000L)
                .confirmedAmount(1000L)
                .closesAt(CLOSES_AT)
                .professorId("prof-smith")
                .recipientUserIds(List.of("prof-smith", "student-1", "student-2"))
                .build();

        String json = objectMapper.writeValueAsString(payload);
        JsonNode root = objectMapper.readTree(json);

        assertThat(root.get("benefit_type").asText()).isEqualTo("EXTERNAL");
        assertThat(root.get("benefit_title").asText()).isEqualTo("Puntos extra examen");
        assertThat(root.get("confirmed_amount").asLong()).isEqualTo(1000L);
        assertThat(root.has("coins_outcome")).isFalse();
        assertThat(root.has("cancel_reason")).isFalse();
    }

    @Test
    @DisplayName("COLLECTIVE_GOAL_FAILED: includes coins_outcome and omits cancel_reason")
    void failedPayloadSerializesProperly() throws Exception {
        GoalNotificationPayloadDto payloadRefund = GoalNotificationPayloadDto.builder()
                .goalId(GOAL_REF)
                .courseId("c-prog4-2026")
                .title("Meta Fallida")
                .benefitType(GoalBenefitType.ITEM)
                .benefitTitle("Escudo Protector")
                .targetAmount(500L)
                .confirmedAmount(200L)
                .closesAt(CLOSES_AT)
                .professorId("prof-smith")
                .recipientUserIds(List.of("prof-smith", "student-1"))
                .coinsOutcome(GoalCoinsOutcome.REFUNDED)
                .build();

        String json = objectMapper.writeValueAsString(payloadRefund);
        JsonNode root = objectMapper.readTree(json);

        assertThat(root.get("coins_outcome").asText()).isEqualTo("REFUNDED");
        assertThat(root.has("cancel_reason")).isFalse();

        GoalNotificationPayloadDto payloadForfeit = GoalNotificationPayloadDto.builder()
                .goalId(GOAL_REF)
                .courseId("c-prog4-2026")
                .title("Meta Fallida")
                .benefitType(GoalBenefitType.ITEM)
                .benefitTitle("Escudo Protector")
                .targetAmount(500L)
                .confirmedAmount(200L)
                .closesAt(CLOSES_AT)
                .professorId("prof-smith")
                .recipientUserIds(List.of("prof-smith", "student-1"))
                .coinsOutcome(GoalCoinsOutcome.FORFEITED)
                .build();

        JsonNode rootForfeit = objectMapper.readTree(objectMapper.writeValueAsString(payloadForfeit));
        assertThat(rootForfeit.get("coins_outcome").asText()).isEqualTo("FORFEITED");
    }

    @Test
    @DisplayName("COLLECTIVE_GOAL_CANCELLED: includes coins_outcome=REFUNDED and cancel_reason")
    void cancelledPayloadSerializesProperly() throws Exception {
        GoalNotificationPayloadDto payloadProfessor = GoalNotificationPayloadDto.builder()
                .goalId(GOAL_REF)
                .courseId("c-prog4-2026")
                .title("Meta Cancelada")
                .benefitType(GoalBenefitType.ITEM)
                .benefitTitle("Escudo Protector")
                .targetAmount(500L)
                .confirmedAmount(300L)
                .closesAt(CLOSES_AT)
                .professorId("prof-smith")
                .recipientUserIds(List.of("student-1"))
                .coinsOutcome(GoalCoinsOutcome.REFUNDED)
                .cancelReason(GoalCancelReason.PROFESSOR)
                .build();

        String jsonProfessor = objectMapper.writeValueAsString(payloadProfessor);
        JsonNode rootProfessor = objectMapper.readTree(jsonProfessor);

        assertThat(rootProfessor.get("coins_outcome").asText()).isEqualTo("REFUNDED");
        assertThat(rootProfessor.get("cancel_reason").asText()).isEqualTo("PROFESSOR");

        GoalNotificationPayloadDto payloadArchived = GoalNotificationPayloadDto.builder()
                .goalId(GOAL_REF)
                .courseId("c-prog4-2026")
                .title("Meta Cancelada Curso Archivado")
                .benefitType(GoalBenefitType.ITEM)
                .benefitTitle("Escudo Protector")
                .targetAmount(500L)
                .confirmedAmount(300L)
                .closesAt(CLOSES_AT)
                .professorId("prof-smith")
                .recipientUserIds(List.of("prof-smith", "student-1"))
                .coinsOutcome(GoalCoinsOutcome.REFUNDED)
                .cancelReason(GoalCancelReason.COURSE_ARCHIVED)
                .build();

        JsonNode rootArchived = objectMapper.readTree(objectMapper.writeValueAsString(payloadArchived));
        assertThat(rootArchived.get("coins_outcome").asText()).isEqualTo("REFUNDED");
        assertThat(rootArchived.get("cancel_reason").asText()).isEqualTo("COURSE_ARCHIVED");
    }

    @Test
    @DisplayName("Large amounts: serializes 3000000000 without 32-bit integer overflow")
    void largeAmountPayloadSerializesProperly() throws Exception {
        GoalNotificationPayloadDto payload = GoalNotificationPayloadDto.builder()
                .goalId(GOAL_REF)
                .courseId("c-prog4-2026")
                .title("Meta Gran Escala")
                .benefitType(GoalBenefitType.ITEM)
                .benefitTitle("Escudo Protector")
                .targetAmount(3_000_000_000L)
                .confirmedAmount(3_000_000_000L)
                .closesAt(CLOSES_AT)
                .professorId("prof-smith")
                .recipientUserIds(List.of("student-1"))
                .build();

        String json = objectMapper.writeValueAsString(payload);
        JsonNode root = objectMapper.readTree(json);

        assertThat(root.get("target_amount").asLong()).isEqualTo(3_000_000_000L);
        assertThat(root.get("confirmed_amount").asLong()).isEqualTo(3_000_000_000L);
    }
}
