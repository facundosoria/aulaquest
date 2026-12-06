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
 * Unit tests for {@link ChestRewardCreditPayloadDto} (DEC-034).
 */
class ChestRewardCreditPayloadDtoTest {

    private static final String ORDER_REF = "c73e1c66-419b-4b21-b0db-6e65b7f1165d";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("Serialization outputs the 4 snake_case wire fields in order and never the internal order id")
    void serialization_should_respectTheWireOrder() throws Exception {
        ChestRewardCreditPayloadDto payload = new ChestRewardCreditPayloadDto(
                "usr-student-001", "COURSE_PROG4_2026", ORDER_REF, 150, 42L);

        assertThat(objectMapper.writeValueAsString(payload)).isEqualTo(
                "{\"student_id\":\"usr-student-001\",\"course_id\":\"COURSE_PROG4_2026\","
                        + "\"order_id\":\"" + ORDER_REF + "\",\"amount\":150}");
        assertThat(((OrderScopedPayload) payload).aggregateOrderId()).isEqualTo(42L);
    }

    @Test
    @DisplayName("The amount goes from 1 to the maximum of a coins prize")
    void amount_should_beWithinTheCoinsPrizeRange() {
        assertThat(new ChestRewardCreditPayloadDto("s", "c", ORDER_REF, 1, 42L).amount()).isEqualTo(1);
        assertThat(new ChestRewardCreditPayloadDto("s", "c", ORDER_REF, ChestLimits.MAX_COIN_PRIZE, 42L).amount())
                .isEqualTo(ChestLimits.MAX_COIN_PRIZE);
        assertThatThrownBy(() -> new ChestRewardCreditPayloadDto("s", "c", ORDER_REF, 0, 42L))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("amount");
        assertThatThrownBy(() -> new ChestRewardCreditPayloadDto("s", "c", ORDER_REF,
                ChestLimits.MAX_COIN_PRIZE + 1, 42L))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("amount");
        assertThatThrownBy(() -> new ChestRewardCreditPayloadDto("s", "c", ORDER_REF, null, 42L))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("amount");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "c73e1c66-419b-4b21-b0db-6e65b7f1165d0"})
    @DisplayName("orderId null, blank or longer than 36 characters throws exception")
    void invalidOrderId_should_throw(String orderId) {
        assertThatThrownBy(() -> new ChestRewardCreditPayloadDto("s", "c", orderId, 150, 42L))
                .isInstanceOf(RuntimeException.class).hasMessageContaining("orderId");
    }

    @Test
    @DisplayName("studentId or courseId blank or longer than 36 characters, and a null order id, throw")
    void invalidIdentifiers_should_throw() {
        String tooLong = "x".repeat(37);

        assertThatThrownBy(() -> new ChestRewardCreditPayloadDto(tooLong, "c", ORDER_REF, 150, 42L))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("studentId");
        assertThatThrownBy(() -> new ChestRewardCreditPayloadDto("s", " ", ORDER_REF, 150, 42L))
                .isInstanceOf(RuntimeException.class).hasMessageContaining("courseId");
        assertThatThrownBy(() -> new ChestRewardCreditPayloadDto("s", "c", ORDER_REF, 150, null))
                .isInstanceOf(NullPointerException.class);
    }
}
