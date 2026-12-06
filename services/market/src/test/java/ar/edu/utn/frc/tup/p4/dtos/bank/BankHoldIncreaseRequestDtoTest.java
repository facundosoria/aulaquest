package ar.edu.utn.frc.tup.p4.dtos.bank;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link BankHoldIncreaseRequestDto} (US-9472 T02): the
 * {@code HOLD_INCREASE_REQUESTED} payload carries only {@code hold_id} and
 * the new total in {@code new_total_amount}.
 */
class BankHoldIncreaseRequestDtoTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("Given a hold and a new total, when serialized, then only hold_id and new_total_amount are sent")
    void serializesOnlyContractFields() throws Exception {
        BankHoldIncreaseRequestDto request = new BankHoldIncreaseRequestDto("hld-acc-001", new BigDecimal("250.00"));

        JsonNode json = objectMapper.readTree(objectMapper.writeValueAsString(request));

        assertThat(json.size()).isEqualTo(2);
        assertThat(json.get("hold_id").asText()).isEqualTo("hld-acc-001");
        assertThat(json.get("new_total_amount").decimalValue()).isEqualByComparingTo("250.00");
    }

    @Test
    @DisplayName("Given the wire JSON, when deserialized, then the record round-trips")
    void deserializesSnakeCaseJson() throws Exception {
        BankHoldIncreaseRequestDto request = objectMapper.readValue(
                "{\"hold_id\":\"hld-acc-001\",\"new_total_amount\":250.00}", BankHoldIncreaseRequestDto.class);

        assertThat(request.holdId()).isEqualTo("hld-acc-001");
        assertThat(request.newTotalAmount()).isEqualByComparingTo("250.00");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    @DisplayName("Given a null or blank holdId, when constructed, then it is refused")
    void refusesBlankHoldId(String holdId) {
        assertThatThrownBy(() -> new BankHoldIncreaseRequestDto(holdId, BigDecimal.TEN))
                .isInstanceOfAny(NullPointerException.class, IllegalArgumentException.class)
                .hasMessageContaining("holdId");
    }

    @Test
    @DisplayName("Given a null new total, when constructed, then it is refused")
    void refusesNullNewTotal() {
        assertThatThrownBy(() -> new BankHoldIncreaseRequestDto("hld-1", null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("newTotalAmount");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "0.00", "-1"})
    @DisplayName("Given a new total not greater than 0, when constructed, then it is refused")
    void refusesNonPositiveNewTotal(String amount) {
        assertThatThrownBy(() -> new BankHoldIncreaseRequestDto("hld-1", new BigDecimal(amount)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("newTotalAmount");
    }
}
