package ar.edu.utn.frc.tup.p4.dtos.bank;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link HoldEventDto} (US-138 T07, design KD9/KD10): the
 * flat wire payload shape shared by every {@code accounting.holds.events}
 * outcome.
 */
class HoldEventDtoTest {

    @Test
    @DisplayName("Given every field, when the record is constructed, then its accessors round-trip each value")
    void constructorRoundTripsAllFields() {
        Instant expiresAt = Instant.parse("2026-09-25T12:05:00Z");
        BigDecimal amount = new BigDecimal("350.00");

        HoldEventDto payload = new HoldEventDto("evt-1234", "hld-mock-42", expiresAt,
                "INSUFFICIENT_FUNDS", "[MOCK] insufficient funds", amount);

        assertThat(payload.correlationId()).isEqualTo("evt-1234");
        assertThat(payload.holdId()).isEqualTo("hld-mock-42");
        assertThat(payload.expiresAt()).isEqualTo(expiresAt);
        assertThat(payload.reason()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(payload.message()).isEqualTo("[MOCK] insufficient funds");
        assertThat(payload.amount()).isEqualByComparingTo(amount);
    }

    @Test
    @DisplayName("Given a HOLD_CREATED-shaped payload, when only correlationId/holdId/expiresAt are set, "
            + "then the remaining fields are null")
    void createdShapedPayloadLeavesRejectionAndAmountFieldsNull() {
        HoldEventDto payload = new HoldEventDto("evt-1234", "hld-mock-42",
                Instant.parse("2026-09-25T12:05:00Z"), null, null, null);

        assertThat(payload.reason()).isNull();
        assertThat(payload.message()).isNull();
        assertThat(payload.amount()).isNull();
    }
}
