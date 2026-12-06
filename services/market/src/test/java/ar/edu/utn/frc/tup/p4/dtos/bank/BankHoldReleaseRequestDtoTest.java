package ar.edu.utn.frc.tup.p4.dtos.bank;

import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link BankHoldReleaseRequestDto} (US-138 T07, US-5193 T08).
 */
class BankHoldReleaseRequestDtoTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("Given typed enum, when constructed, then accessors round-trip each value")
    void roundTripsTypedFields() {
        BankHoldReleaseRequestDto request = new BankHoldReleaseRequestDto(
                "evt-1234", "hld-mock-42", BankHoldReleaseReason.PURCHASE_NOT_COMPLETED);

        assertThat(request.correlationId()).isEqualTo("evt-1234");
        assertThat(request.holdId()).isEqualTo("hld-mock-42");
        assertThat(request.releaseReason()).isEqualTo(BankHoldReleaseReason.PURCHASE_NOT_COMPLETED);
    }

    @Test
    @DisplayName("Given null typed enum, constructor throws NullPointerException")
    void throwsOnNullTypedEnum() {
        assertThatThrownBy(() -> new BankHoldReleaseRequestDto("evt-1", "hld-1", (BankHoldReleaseReason) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("releaseReason must not be null");
    }

    @ParameterizedTest
    @EnumSource(BankHoldReleaseReason.class)
    @DisplayName("Given any releaseReason constant, JSON serialization and deserialization preserves the enum")
    void serializesAndDeserializesJson(BankHoldReleaseReason reason) throws Exception {
        BankHoldReleaseRequestDto original = new BankHoldReleaseRequestDto("evt-1", "hld-99", reason);
        String json = objectMapper.writeValueAsString(original);

        assertThat(json).contains("\"release_reason\":\"" + reason.name() + "\"");

        BankHoldReleaseRequestDto deserialized = objectMapper.readValue(json, BankHoldReleaseRequestDto.class);
        assertThat(deserialized).isEqualTo(original);
    }
}
