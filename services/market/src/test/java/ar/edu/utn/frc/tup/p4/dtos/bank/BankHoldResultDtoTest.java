package ar.edu.utn.frc.tup.p4.dtos.bank;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link BankHoldResultDto} (US-138 T07, design D3/D5): a
 * sealed interface with exactly the {@code Granted}/{@code Rejected}
 * permitted subtypes. {@code Granted} adds {@code correlationId} (D5);
 * {@code Rejected} drops {@code currentBalance}/{@code requiredAmount}
 * entirely, mapping only {@code reason}/{@code message} (D3, confirmed).
 */
class BankHoldResultDtoTest {

    @Test
    @DisplayName("Given the sealed interface, when inspected, then it permits exactly Granted and Rejected")
    void sealedInterfacePermitsExactlyGrantedAndRejected() {
        Class<?>[] permitted = BankHoldResultDto.class.getPermittedSubclasses();

        assertThat(BankHoldResultDto.class.isSealed()).isTrue();
        assertThat(permitted).containsExactlyInAnyOrder(
                BankHoldResultDto.Granted.class, BankHoldResultDto.Rejected.class);
    }

    @Test
    @DisplayName("Given correlationId/holdId/expiresAt, when Granted is constructed, then its accessors round-trip all")
    void grantedRoundTripsAllFields() {
        Instant expiresAt = Instant.parse("2026-09-25T12:05:00Z");

        BankHoldResultDto.Granted granted = new BankHoldResultDto.Granted("evt-1234", "hld-mock-42", expiresAt);

        assertThat(granted.correlationId()).isEqualTo("evt-1234");
        assertThat(granted.holdId()).isEqualTo("hld-mock-42");
        assertThat(granted.expiresAt()).isEqualTo(expiresAt);
        assertThat((BankHoldResultDto) granted).isInstanceOf(BankHoldResultDto.class);
    }

    @Test
    @DisplayName("Given reason/message, when Rejected is constructed, then its accessors round-trip both and expose "
            + "no currentBalance or requiredAmount field")
    void rejectedRoundTripsReasonAndMessage_noBalanceFields() {
        BankHoldResultDto.Rejected rejected = new BankHoldResultDto.Rejected(
                "INSUFFICIENT_FUNDS", "[MOCK] insufficient funds");

        assertThat(rejected.reason()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(rejected.message()).isEqualTo("[MOCK] insufficient funds");
        assertThat((BankHoldResultDto) rejected).isInstanceOf(BankHoldResultDto.class);
        assertThat(BankHoldResultDto.Rejected.class.getRecordComponents())
                .extracting(java.lang.reflect.RecordComponent::getName)
                .doesNotContain("currentBalance", "requiredAmount");
    }
}
