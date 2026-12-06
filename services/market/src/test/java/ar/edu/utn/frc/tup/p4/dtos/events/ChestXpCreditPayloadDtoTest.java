package ar.edu.utn.frc.tup.p4.dtos.events;

import ar.edu.utn.frc.tup.p4.models.ChestLimits;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link ChestXpCreditPayloadDto} (DEC-033).
 */
class ChestXpCreditPayloadDtoTest {

    private static final String ORDER_REF = "c73e1c66-419b-4b21-b0db-6e65b7f1165d";
    private static final String S = "3b9e7d21-0c6a-4f58-8e2b-5d1a9c7f4e60";
    private static final String C = "8a1f3c52-6d4e-4b7a-9c0d-2e5f7a9b1c3d";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("Serialization outputs the 4 snake_case wire fields in order and never the internal order id")
    void serialization_should_respectTheWireOrder() throws Exception {
        ChestXpCreditPayloadDto payload = new ChestXpCreditPayloadDto(
                S, C, ORDER_REF, 300, 42L);

        assertThat(objectMapper.writeValueAsString(payload)).isEqualTo(
                "{\"student_id\":\"" + S + "\",\"course_id\":\"" + C + "\","
                        + "\"order_id\":\"" + ORDER_REF + "\",\"amount\":300}");
        assertThat(((OrderScopedPayload) payload).aggregateOrderId()).isEqualTo(42L);
    }

    @Test
    @DisplayName("The amount goes from 1 to the maximum of an XP prize")
    void amount_should_beWithinTheXpPrizeRange() {
        assertThat(new ChestXpCreditPayloadDto(S, C, ORDER_REF, 1, 42L).amount()).isEqualTo(1);
        assertThat(new ChestXpCreditPayloadDto(S, C, ORDER_REF, ChestLimits.MAX_XP_PRIZE, 42L).amount())
                .isEqualTo(ChestLimits.MAX_XP_PRIZE);
        assertThatThrownBy(() -> new ChestXpCreditPayloadDto(S, C, ORDER_REF, 0, 42L))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("amount");
        assertThatThrownBy(() -> new ChestXpCreditPayloadDto(S, C, ORDER_REF,
                ChestLimits.MAX_XP_PRIZE + 1, 42L))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("amount");
        assertThatThrownBy(() -> new ChestXpCreditPayloadDto(S, C, ORDER_REF, null, 42L))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("amount");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "c73e1c66-419b-4b21-b0db-6e65b7f1165d0"})
    @DisplayName("orderId null, blank or longer than 36 characters throws exception")
    void invalidOrderId_should_throw(String orderId) {
        assertThatThrownBy(() -> new ChestXpCreditPayloadDto(S, C, orderId, 300, 42L))
                .isInstanceOf(RuntimeException.class).hasMessageContaining("orderId");
    }

    @Test
    @DisplayName("A studentId or courseId that is not a UUID, and a null internal order id, throw")
    void invalidIdentifiers_should_throw() {
        assertThatThrownBy(() -> new ChestXpCreditPayloadDto("usr-student-001", C, ORDER_REF, 300, 42L))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("studentId");
        assertThatThrownBy(() -> new ChestXpCreditPayloadDto(S, "COURSE_PROG4_2026", ORDER_REF, 300, 42L))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("courseId");
        assertThatThrownBy(() -> new ChestXpCreditPayloadDto(S, " ", ORDER_REF, 300, 42L))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("courseId");
        assertThatThrownBy(() -> new ChestXpCreditPayloadDto(null, C, ORDER_REF, 300, 42L))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("studentId");
        assertThatThrownBy(() -> new ChestXpCreditPayloadDto(S, C, ORDER_REF, 300, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("A legacy numeric order id is still accepted: only the student and the cohort must be UUIDs")
    void numericOrderId_should_beAccepted() {
        assertThat(new ChestXpCreditPayloadDto(S, C, "12345", 300, 42L).orderId()).isEqualTo("12345");
    }
}
