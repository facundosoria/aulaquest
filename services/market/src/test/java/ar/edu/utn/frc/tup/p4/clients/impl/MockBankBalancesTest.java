package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link MockBankBalances} (US-1013 T01).
 */
class MockBankBalancesTest {

    private static final String STUDENT = "42";
    private static final String COURSE = "COURSE_PROG4_2026";

    private final MessagingProperties properties = new MessagingProperties();

    private MockBankBalances balances() {
        return new MockBankBalances(properties);
    }

    private static BigDecimal coins(String value) {
        return new BigDecimal(value);
    }

    @Test
    @DisplayName("tryReserve: with no balance configured every hold is granted and nothing is tracked")
    void tryReserve_shouldGrantAnyAmount_whenNoBalanceIsConfigured() {
        MockBankBalances balances = balances();

        assertThat(balances.tryReserve("h-1", STUDENT, COURSE, coins("1000000"))).isTrue();
        assertThat(balances.balanceOf(STUDENT, COURSE)).isEmpty();
    }

    @Test
    @DisplayName("tryReserve: a null amount fails clearly when a balance is configured and is ignored when not")
    void tryReserve_shouldRejectANullAmount_onlyWhenABalanceIsConfigured() {
        assertThat(balances().tryReserve("h-1", STUDENT, COURSE, null)).isTrue();

        properties.getMock().getBank().setDefaultBalance(coins("100"));

        assertThatThrownBy(() -> balances().tryReserve("h-2", STUDENT, COURSE, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("amount");
    }

    @Test
    @DisplayName("tryReserve: the default balance applies to a student without an override")
    void tryReserve_shouldUseDefaultBalance() {
        properties.getMock().getBank().setDefaultBalance(coins("100"));
        MockBankBalances balances = balances();

        assertThat(balances.tryReserve("h-1", STUDENT, COURSE, coins("60"))).isTrue();
        assertThat(balances.balanceOf(STUDENT, COURSE)).contains(coins("40"));
        assertThat(balances.tryReserve("h-2", STUDENT, COURSE, coins("60"))).isFalse();
        assertThat(balances.balanceOf(STUDENT, COURSE)).contains(coins("40"));
    }

    @Test
    @DisplayName("tryReserve: a student and course override wins over the default and is isolated per course")
    void tryReserve_shouldPreferTheStudentCourseOverride() {
        properties.getMock().getBank().setDefaultBalance(coins("1000"));
        properties.getMock().getBank().getBalances().put(STUDENT + ":" + COURSE, coins("10"));
        MockBankBalances balances = balances();

        assertThat(balances.tryReserve("h-1", STUDENT, COURSE, coins("50"))).isFalse();
        assertThat(balances.tryReserve("h-2", STUDENT, "OTHER_COURSE", coins("50"))).isTrue();
    }

    @Test
    @DisplayName("tryReserve: asking again for a reserved hold does not charge twice")
    void tryReserve_shouldNotChargeTwice_forTheSameHold() {
        properties.getMock().getBank().setDefaultBalance(coins("100"));
        MockBankBalances balances = balances();

        balances.tryReserve("h-1", STUDENT, COURSE, coins("60"));

        assertThat(balances.tryReserve("h-1", STUDENT, COURSE, coins("60"))).isTrue();
        assertThat(balances.balanceOf(STUDENT, COURSE)).contains(coins("40"));
    }

    @Test
    @DisplayName("release: gives the coins of a held order back")
    void release_shouldRefundTheHeldCoins() {
        properties.getMock().getBank().setDefaultBalance(coins("100"));
        MockBankBalances balances = balances();
        balances.tryReserve("h-1", STUDENT, COURSE, coins("60"));

        balances.release("h-1");

        assertThat(balances.balanceOf(STUDENT, COURSE)).contains(coins("100"));
    }

    @Test
    @DisplayName("confirm: keeps the coins charged, so a later release of the same hold refunds nothing")
    void confirm_shouldKeepTheCoinsCharged() {
        properties.getMock().getBank().setDefaultBalance(coins("100"));
        MockBankBalances balances = balances();
        balances.tryReserve("h-1", STUDENT, COURSE, coins("60"));

        balances.confirm("h-1");
        balances.release("h-1");

        assertThat(balances.balanceOf(STUDENT, COURSE)).contains(coins("40"));
    }

    @Test
    @DisplayName("credit: adds to a finite balance")
    void credit_shouldAddToAFiniteBalance() {
        properties.getMock().getBank().setDefaultBalance(coins("100"));
        MockBankBalances balances = balances();

        assertThat(balances.credit(STUDENT, COURSE, coins("50"))).isEqualByComparingTo("150");
        assertThat(balances.balanceOf(STUDENT, COURSE)).contains(coins("150"));
    }

    @Test
    @DisplayName("credit: an unlimited pair becomes finite and starts from zero")
    void credit_shouldStartFromZero_whenUnlimited() {
        MockBankBalances balances = balances();

        assertThat(balances.credit(STUDENT, COURSE, coins("30"))).isEqualByComparingTo("30");
        assertThat(balances.balanceOf(STUDENT, COURSE)).contains(coins("30"));
        assertThat(balances.tryReserve("h-1", STUDENT, COURSE, coins("40"))).isFalse();
    }

    @Test
    @DisplayName("credit: a zero, negative or null amount is rejected and changes nothing")
    void credit_shouldRejectAnInvalidAmount() {
        MockBankBalances balances = balances();

        assertThatThrownBy(() -> balances.credit(STUDENT, COURSE, coins("0")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> balances.credit(STUDENT, COURSE, coins("-5")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> balances.credit(STUDENT, COURSE, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(balances.balanceOf(STUDENT, COURSE)).isEmpty();
    }

    @Test
    @DisplayName("setBalance: replaces the available balance exactly, including with zero")
    void setBalance_shouldReplaceTheAvailableBalance() {
        properties.getMock().getBank().setDefaultBalance(coins("100"));
        MockBankBalances balances = balances();
        balances.tryReserve("h-1", STUDENT, COURSE, coins("60"));

        balances.setBalance(STUDENT, COURSE, coins("0"));

        assertThat(balances.balanceOf(STUDENT, COURSE)).contains(coins("0"));
        assertThat(balances.tryReserve("h-2", STUDENT, COURSE, coins("1"))).isFalse();
    }

    @Test
    @DisplayName("setBalance: a negative or null balance is rejected")
    void setBalance_shouldRejectAnInvalidBalance() {
        MockBankBalances balances = balances();

        assertThatThrownBy(() -> balances.setBalance(STUDENT, COURSE, coins("-1")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> balances.setBalance(STUDENT, COURSE, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("setBalance: a hold released afterwards adds back on top of the new balance")
    void setBalance_shouldKeepReleaseSemantics() {
        properties.getMock().getBank().setDefaultBalance(coins("100"));
        MockBankBalances balances = balances();
        balances.tryReserve("h-1", STUDENT, COURSE, coins("60"));
        balances.setBalance(STUDENT, COURSE, coins("10"));

        balances.release("h-1");

        assertThat(balances.balanceOf(STUDENT, COURSE)).contains(coins("70"));
    }

    @Test
    @DisplayName("release: an unknown hold is ignored")
    void release_shouldIgnoreAnUnknownHold() {
        properties.getMock().getBank().setDefaultBalance(coins("100"));
        MockBankBalances balances = balances();

        balances.release("unknown");

        assertThat(balances.balanceOf(STUDENT, COURSE)).contains(coins("100"));
    }

    @Test
    @DisplayName("tryIncrease: a hold granted without a configured balance is increased without tracking anything "
            + "(US-9472 T02)")
    void tryIncrease_shouldGrant_whenTheHoldHasNoReservation() {
        MockBankBalances balances = balances();
        balances.tryReserve("h-1", STUDENT, COURSE, coins("100"));

        assertThat(balances.tryIncrease("h-1", coins("1000000"))).isTrue();
        assertThat(balances.balanceOf(STUDENT, COURSE)).isEmpty();
    }

    @Test
    @DisplayName("tryIncrease: only the difference to the new total is taken from the balance")
    void tryIncrease_shouldReserveOnlyTheDifference() {
        properties.getMock().getBank().setDefaultBalance(coins("400"));
        MockBankBalances balances = balances();
        balances.tryReserve("h-1", STUDENT, COURSE, coins("100"));

        assertThat(balances.tryIncrease("h-1", coins("250"))).isTrue();
        assertThat(balances.balanceOf(STUDENT, COURSE)).contains(coins("150"));
    }

    @Test
    @DisplayName("tryIncrease: a balance lower than the difference refuses the increase and changes nothing")
    void tryIncrease_shouldRefuse_whenTheBalanceIsShort() {
        properties.getMock().getBank().setDefaultBalance(coins("150"));
        MockBankBalances balances = balances();
        balances.tryReserve("h-1", STUDENT, COURSE, coins("100"));

        assertThat(balances.tryIncrease("h-1", coins("250"))).isFalse();
        assertThat(balances.balanceOf(STUDENT, COURSE)).contains(coins("50"));
        balances.release("h-1");
        assertThat(balances.balanceOf(STUDENT, COURSE)).contains(coins("150"));
    }

    @Test
    @DisplayName("tryIncrease: releasing an increased hold gives back its new total")
    void tryIncrease_shouldReleaseTheNewTotal() {
        properties.getMock().getBank().setDefaultBalance(coins("400"));
        MockBankBalances balances = balances();
        balances.tryReserve("h-1", STUDENT, COURSE, coins("100"));
        balances.tryIncrease("h-1", coins("250"));

        balances.release("h-1");

        assertThat(balances.balanceOf(STUDENT, COURSE)).contains(coins("400"));
    }

    @Test
    @DisplayName("tryIncrease: a hold that was never granted is refused (US-9472 T06)")
    void tryIncrease_shouldRefuse_whenTheHoldIsUnknown() {
        assertThat(balances().tryIncrease("unknown", coins("250"))).isFalse();
    }

    @Test
    @DisplayName("tryIncrease: a released hold is refused and the balance does not change")
    void tryIncrease_shouldRefuse_whenTheHoldWasReleased() {
        properties.getMock().getBank().setDefaultBalance(coins("400"));
        MockBankBalances balances = balances();
        balances.tryReserve("h-1", STUDENT, COURSE, coins("100"));
        balances.release("h-1");

        assertThat(balances.tryIncrease("h-1", coins("250"))).isFalse();
        assertThat(balances.balanceOf(STUDENT, COURSE)).contains(coins("400"));
    }

    @Test
    @DisplayName("amountOf: tracks the held amount, with or without a balance, until a confirm or a release")
    void amountOf_shouldTrackThePendingHold() {
        MockBankBalances balances = balances();
        balances.tryReserve("h-1", STUDENT, COURSE, coins("100"));
        balances.tryReserve("h-2", STUDENT, COURSE, coins("30"));
        balances.tryIncrease("h-1", coins("250"));

        assertThat(balances.amountOf("h-1")).contains(coins("250"));
        balances.confirm("h-1");
        balances.release("h-2");

        assertThat(balances.amountOf("h-1")).isEmpty();
        assertThat(balances.amountOf("h-2")).isEmpty();
        assertThat(balances.amountOf("unknown")).isEmpty();
    }

    @Test
    @DisplayName("release: a hold granted while the pair was unlimited gives nothing back")
    void release_shouldNotCreateABalance_forAnUnlimitedHold() {
        MockBankBalances balances = balances();
        balances.tryReserve("h-1", STUDENT, COURSE, coins("100"));
        balances.credit(STUDENT, COURSE, coins("10"));

        balances.release("h-1");

        assertThat(balances.balanceOf(STUDENT, COURSE)).contains(coins("10"));
    }

    @Test
    @DisplayName("releaseAll: releases every pending hold of the pair only, refunding the finite ones")
    void releaseAll_shouldReleaseOnlyThePendingHoldsOfThePair() {
        MockBankBalances balances = balances();
        balances.tryReserve("h-unlimited", STUDENT, COURSE, coins("500"));
        balances.credit(STUDENT, COURSE, coins("100"));
        balances.tryReserve("h-finite", STUDENT, COURSE, coins("60"));
        balances.tryReserve("h-confirmed", STUDENT, COURSE, coins("10"));
        balances.confirm("h-confirmed");
        balances.tryReserve("h-other-course", STUDENT, "OTHER_COURSE", coins("20"));
        balances.tryReserve("h-other-student", "43", COURSE, coins("20"));

        assertThat(balances.releaseAll(STUDENT, COURSE)).containsExactlyInAnyOrder("h-unlimited", "h-finite");
        assertThat(balances.balanceOf(STUDENT, COURSE)).contains(coins("90"));
        assertThat(balances.amountOf("h-other-course")).contains(coins("20"));
        assertThat(balances.amountOf("h-other-student")).contains(coins("20"));
    }

    @Test
    @DisplayName("releaseAll: a pair without pending holds releases nothing")
    void releaseAll_shouldReturnNothing_whenThePairHasNoPendingHolds() {
        assertThat(balances().releaseAll(STUDENT, COURSE)).isEmpty();
    }

    @Test
    @DisplayName("extendHolds: persisted expiration prevents subsequent shortening")
    void extendHolds_shouldPersistNewExpiresAt_andRejectSubsequentShortening() {
        MockBankBalances balances = balances();
        Instant now = Instant.parse("2026-10-17T12:00:00Z");
        Instant t1 = now.plusSeconds(3600);
        Instant t2 = now.plusSeconds(7200);
        Instant t3 = now.plusSeconds(10800);
        String orderId = "order-persist";

        balances.tryReserve("h-1", STUDENT, COURSE, coins("10"), orderId, t1, "COLLECTIVE_PURCHASE");

        MockBankBalances.ExtendResult first = balances.extendHolds(orderId, t3, now);
        assertThat(first.shortened()).isFalse();
        assertThat(first.extendedHoldIds()).containsExactly("h-1");
        assertThat(balances.expiresAtOf("h-1")).contains(t3);

        MockBankBalances.ExtendResult second = balances.extendHolds(orderId, t2, now);
        assertThat(second.shortened()).isTrue();
        assertThat(second.extendedHoldIds()).isEmpty();
        assertThat(balances.expiresAtOf("h-1")).contains(t3);
    }

    @Test
    @DisplayName("extendHolds: is atomic and modifies nothing if any hold would be shortened")
    void extendHolds_shouldBeAtomic_whenOneHoldRejectsIntermediateDate() {
        MockBankBalances balances = balances();
        Instant now = Instant.parse("2026-10-17T12:00:00Z");
        Instant t1 = now.plusSeconds(3600);
        Instant t2 = now.plusSeconds(7200);
        Instant t3 = now.plusSeconds(10800);
        String orderId = "order-atomic";

        balances.tryReserve("h-1", "s1", COURSE, coins("10"), orderId, t1, "COLLECTIVE_PURCHASE");
        balances.tryReserve("h-2", "s2", COURSE, coins("10"), orderId, t3, "COLLECTIVE_PURCHASE");

        MockBankBalances.ExtendResult result = balances.extendHolds(orderId, t2, now);
        assertThat(result.shortened()).isTrue();
        assertThat(result.extendedHoldIds()).isEmpty();
        assertThat(balances.expiresAtOf("h-1")).contains(t1);
        assertThat(balances.expiresAtOf("h-2")).contains(t3);
    }

    @Test
    @DisplayName("extendHolds: excludes expired, confirmed, released, direct purchase and other order holds")
    void extendHolds_shouldExcludeExpired_confirmedReleased_andDirectPurchaseHolds() {
        MockBankBalances balances = balances();
        Instant now = Instant.parse("2026-10-17T12:00:00Z");
        Instant future = now.plusSeconds(3600);
        Instant extended = now.plusSeconds(7200);
        String orderId = "order-filter";

        balances.tryReserve("h-active", "s1", COURSE, coins("10"), orderId, future, "COLLECTIVE_PURCHASE");
        balances.tryReserve("h-expired", "s2", COURSE, coins("10"), orderId, now.minusSeconds(60),
                "COLLECTIVE_PURCHASE");
        balances.tryReserve("h-confirmed", "s3", COURSE, coins("10"), orderId, future, "COLLECTIVE_PURCHASE");
        balances.confirm("h-confirmed");
        balances.tryReserve("h-released", "s4", COURSE, coins("10"), orderId, future, "COLLECTIVE_PURCHASE");
        balances.release("h-released");
        balances.tryReserve("h-direct", "s5", COURSE, coins("10"), orderId, future, "DIRECT_PURCHASE");
        balances.tryReserve("h-other", "s6", COURSE, coins("10"), "other-order", future, "COLLECTIVE_PURCHASE");

        MockBankBalances.ExtendResult result = balances.extendHolds(orderId, extended, now);
        assertThat(result.shortened()).isFalse();
        assertThat(result.extendedHoldIds()).containsExactly("h-active");
        assertThat(balances.expiresAtOf("h-active")).contains(extended);
        assertThat(balances.expiresAtOf("h-expired")).contains(now.minusSeconds(60));
        assertThat(balances.expiresAtOf("h-confirmed")).isEmpty();
        assertThat(balances.expiresAtOf("h-released")).isEmpty();
        assertThat(balances.expiresAtOf("h-direct")).contains(future);
        assertThat(balances.expiresAtOf("h-other")).contains(future);
    }

    @Test
    @DisplayName("extendHolds: returns extended hold IDs in sorted order")
    void extendHolds_shouldReturnExtendedHoldIdsInSortedOrder() {
        MockBankBalances balances = balances();
        Instant now = Instant.parse("2026-10-17T12:00:00Z");
        Instant future = now.plusSeconds(3600);
        Instant extended = now.plusSeconds(7200);
        String orderId = "order-sort";

        balances.tryReserve("h-z", "s1", COURSE, coins("10"), orderId, future, "COLLECTIVE_PURCHASE");
        balances.tryReserve("h-a", "s2", COURSE, coins("10"), orderId, future, "COLLECTIVE_PURCHASE");
        balances.tryReserve("h-m", "s3", COURSE, coins("10"), orderId, future, "COLLECTIVE_PURCHASE");

        MockBankBalances.ExtendResult result = balances.extendHolds(orderId, extended, now);
        assertThat(result.shortened()).isFalse();
        assertThat(result.extendedHoldIds()).containsExactly("h-a", "h-m", "h-z");
    }

    @Test
    @DisplayName("confirmAll: charges every hold when all are pending and add up to the total (US-9474 T02)")
    void confirmAll_shouldChargeEveryHold_whenTheSetMatches() {
        MockBankBalances balances = balances();
        balances.tryReserve("h-1", STUDENT, COURSE, coins("40"));
        balances.tryReserve("h-2", "43", COURSE, coins("60"));

        assertThat(balances.confirmAll(java.util.List.of("h-1", "h-2"), coins("100.00"))).isTrue();
        assertThat(balances.amountOf("h-1")).isEmpty();
        assertThat(balances.amountOf("h-2")).isEmpty();
    }

    @Test
    @DisplayName("confirmAll: a missing hold or another total charges nothing (US-9474 T02)")
    void confirmAll_shouldChargeNothing_whenTheSetDiffers() {
        MockBankBalances balances = balances();
        balances.tryReserve("h-1", STUDENT, COURSE, coins("40"));

        assertThat(balances.confirmAll(java.util.List.of("h-1", "h-gone"), coins("40"))).isFalse();
        assertThat(balances.confirmAll(java.util.List.of("h-1"), coins("50"))).isFalse();
        assertThat(balances.confirmAll(java.util.List.of(), coins("0"))).isFalse();
        assertThat(balances.amountOf("h-1")).contains(coins("40"));
    }
}
