package ar.edu.utn.frc.tup.p4.dtos.bank;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link BankHoldConfirmResultDto} (US-138 T05; US-138 T07,
 * design D3): a sealed interface with exactly the
 * {@code Confirmed}/{@code Failed} permitted subtypes. {@code Failed} is
 * aligned to the shared {@code HOLD_REJECTED} shape ({@code reason},
 * {@code message}).
 */
class BankHoldConfirmResultDtoTest {

    @Test
    @DisplayName("Given the sealed interface, when inspected, then it permits exactly Confirmed and Failed")
    void sealedInterfacePermitsExactlyConfirmedAndFailed() {
        Class<?>[] permitted = BankHoldConfirmResultDto.class.getPermittedSubclasses();

        assertThat(BankHoldConfirmResultDto.class.isSealed()).isTrue();
        assertThat(permitted).containsExactlyInAnyOrder(
                BankHoldConfirmResultDto.Confirmed.class, BankHoldConfirmResultDto.Failed.class);
    }

    @Test
    @DisplayName("Given amountDebited, when Confirmed is constructed, then its accessor round-trips the value")
    void confirmedRoundTripsAmount() {
        BankHoldConfirmResultDto.Confirmed confirmed =
                new BankHoldConfirmResultDto.Confirmed(new BigDecimal("350.00"));

        assertThat(confirmed.amountDebited()).isEqualByComparingTo(new BigDecimal("350.00"));
        assertThat((BankHoldConfirmResultDto) confirmed).isInstanceOf(BankHoldConfirmResultDto.class);
    }

    @Test
    @DisplayName("Given reason/message, when Failed is constructed, then its accessors round-trip both values")
    void failedRoundTripsReasonAndMessage() {
        BankHoldConfirmResultDto.Failed failed = new BankHoldConfirmResultDto.Failed(
                "INVALID_HOLD_STATE", "[MOCK] confirm failed");

        assertThat(failed.reason()).isEqualTo("INVALID_HOLD_STATE");
        assertThat(failed.message()).isEqualTo("[MOCK] confirm failed");
        assertThat((BankHoldConfirmResultDto) failed).isInstanceOf(BankHoldConfirmResultDto.class);
    }
}
