package ar.edu.utn.frc.tup.p4.dtos.bank;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link BankHoldIncreaseResultDto} (US-9472 T02): a sealed
 * interface with exactly the {@code Increased}/{@code Rejected} permitted
 * subtypes, mirroring {@link BankHoldResultDto}.
 */
class BankHoldIncreaseResultDtoTest {

    @Test
    @DisplayName("Given the sealed interface, when inspected, then it permits exactly Increased and Rejected")
    void sealedInterfacePermitsExactlyIncreasedAndRejected() {
        assertThat(BankHoldIncreaseResultDto.class.isSealed()).isTrue();
        assertThat(BankHoldIncreaseResultDto.class.getPermittedSubclasses()).containsExactlyInAnyOrder(
                BankHoldIncreaseResultDto.Increased.class, BankHoldIncreaseResultDto.Rejected.class);
    }

    @Test
    @DisplayName("Given holdId and totalAmount, when Increased is constructed, then its accessors round-trip both")
    void increasedRoundTripsFields() {
        BankHoldIncreaseResultDto.Increased increased =
                new BankHoldIncreaseResultDto.Increased("hld-acc-001", new BigDecimal("250.00"));

        assertThat(increased.holdId()).isEqualTo("hld-acc-001");
        assertThat(increased.totalAmount()).isEqualByComparingTo("250.00");
    }

    @Test
    @DisplayName("Given reason and message, when Rejected is constructed, then its accessors round-trip both")
    void rejectedRoundTripsFields() {
        BankHoldIncreaseResultDto.Rejected rejected =
                new BankHoldIncreaseResultDto.Rejected("INSUFFICIENT_BALANCE", "Not enough coins");

        assertThat(rejected.reason()).isEqualTo("INSUFFICIENT_BALANCE");
        assertThat(rejected.message()).isEqualTo("Not enough coins");
    }
}
