package ar.edu.utn.frc.tup.p4.dtos.bank;

import ar.edu.utn.frc.tup.p4.models.enums.GoalSettlementType;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link BankCollectivePurchaseConfirmRequestDto} (US-9475 T03, tpi-market#242).
 */
class BankCollectivePurchaseConfirmRequestDtoTest {

    private static final String ORDER_ID = UUID.randomUUID().toString();
    private static final String COURSE_ID = "COURSE-PROG4-2026";
    private static final List<String> HOLD_IDS = List.of("hld-1", "hld-2");
    private static final BigDecimal AMOUNT = new BigDecimal("500.00");

    @Test
    @DisplayName("Constructs successfully when all required fields are valid")
    void shouldConstructValidDto() {
        BankCollectivePurchaseConfirmRequestDto dto = new BankCollectivePurchaseConfirmRequestDto(
                ORDER_ID, COURSE_ID, HOLD_IDS, AMOUNT, GoalSettlementType.GOAL_FORFEITED);

        assertThat(dto.orderId()).isEqualTo(ORDER_ID);
        assertThat(dto.courseId()).isEqualTo(COURSE_ID);
        assertThat(dto.expectedHoldIds()).isEqualTo(HOLD_IDS);
        assertThat(dto.expectedTotalAmount()).isEqualTo(AMOUNT);
        assertThat(dto.settlement()).isEqualTo(GoalSettlementType.GOAL_FORFEITED);
    }

    @Test
    @DisplayName("Rejects null or invalid orderId")
    void shouldRejectInvalidOrderId() {
        assertThatThrownBy(() -> new BankCollectivePurchaseConfirmRequestDto(
                null, COURSE_ID, HOLD_IDS, AMOUNT, GoalSettlementType.GOAL_FORFEITED))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("Rejects null courseId, expectedHoldIds, expectedTotalAmount, or settlement")
    void shouldRejectNullRequiredFields() {
        assertThatThrownBy(() -> new BankCollectivePurchaseConfirmRequestDto(
                ORDER_ID, null, HOLD_IDS, AMOUNT, GoalSettlementType.GOAL_FORFEITED))
                .isInstanceOf(NullPointerException.class);

        assertThatThrownBy(() -> new BankCollectivePurchaseConfirmRequestDto(
                ORDER_ID, COURSE_ID, null, AMOUNT, GoalSettlementType.GOAL_FORFEITED))
                .isInstanceOf(NullPointerException.class);

        assertThatThrownBy(() -> new BankCollectivePurchaseConfirmRequestDto(
                ORDER_ID, COURSE_ID, HOLD_IDS, null, GoalSettlementType.GOAL_FORFEITED))
                .isInstanceOf(NullPointerException.class);

        assertThatThrownBy(() -> new BankCollectivePurchaseConfirmRequestDto(
                ORDER_ID, COURSE_ID, HOLD_IDS, AMOUNT, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("Serializes to JSON in snake_case without correlation_id (tpi-market#242)")
    void shouldSerializeWithoutCorrelationId() throws Exception {
        BankCollectivePurchaseConfirmRequestDto dto = new BankCollectivePurchaseConfirmRequestDto(
                ORDER_ID, COURSE_ID, HOLD_IDS, AMOUNT, GoalSettlementType.GOAL_FORFEITED);

        String json = new ObjectMapper().findAndRegisterModules().writeValueAsString(dto);

        assertThat(json)
                .contains("\"order_id\":\"" + ORDER_ID + "\"")
                .contains("\"course_id\":\"" + COURSE_ID + "\"")
                .contains("\"expected_hold_ids\":[\"hld-1\",\"hld-2\"]")
                .contains("\"expected_total_amount\":500.00")
                .contains("\"settlement\":\"GOAL_FORFEITED\"")
                .doesNotContain("correlation_id");
    }
}
