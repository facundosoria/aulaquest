package ar.edu.utn.frc.tup.p4.services.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Auction settlement retry policy (D3)")
class AuctionSettlementRetryPolicyTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 25, 9, 0);

    private final AuctionSettlementRetryPolicy policy = new AuctionSettlementRetryPolicy(Duration.ofMinutes(5), 3);

    @Test
    void nextAttemptAt_should_waitTheConfiguredTime() {
        assertThat(policy.nextAttemptAt(NOW)).isEqualTo(NOW.plusMinutes(5));
        assertThat(policy.getRetryAfter()).isEqualTo(Duration.ofMinutes(5));
        assertThat(policy.getMaxAttempts()).isEqualTo(3);
    }

    @Test
    void new_should_reject_aNonPositiveWaitOrBudget() {
        assertThatThrownBy(() -> new AuctionSettlementRetryPolicy(Duration.ZERO, 3))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("retry-after");
        assertThatThrownBy(() -> new AuctionSettlementRetryPolicy(null, 3))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new AuctionSettlementRetryPolicy(Duration.ofMinutes(1), 0))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("max-attempts");
    }

    @ParameterizedTest
    @ValueSource(strings = {"HOLD_CONFIRM_REJECTED", "HOLD_RELEASE_REJECTED", "SERVICE_UNAVAILABLE",
            "TIMEOUT: accounting did not answer", "INTERNAL_ERROR"})
    void isTransient_should_beTrue_forTechnicalCauses(String error) {
        assertThat(policy.isTransient(error)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"HOLD_EXPIRED", "HOLD_NOT_FOUND: gone", "INVALID_HOLD_STATE", "ITEM_CREDIT_FAILED",
            "ITEM_NOT_DELIVERABLE", "WINNER_HOLD_UNAVAILABLE", "BID_HAS_NO_HOLD", "BID_ALREADY_RELEASED"})
    void isTransient_should_beFalse_forDefinitiveRejections(String error) {
        assertThat(policy.isTransient(error)).isFalse();
    }

    @ParameterizedTest
    @NullAndEmptySource
    void isTransient_should_beFalse_whenThereIsNoError(String error) {
        assertThat(policy.isTransient(error)).isFalse();
    }
}
