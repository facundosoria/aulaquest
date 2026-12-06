package ar.edu.utn.frc.tup.p4.models.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link OrderRejectionReason}.
 */
class OrderRejectionReasonTest {

    @ParameterizedTest(name = "canonical name \"{0}\" resolves to itself")
    @EnumSource(OrderRejectionReason.class)
    @DisplayName("Given a constant's own canonical name, when fromWireCode is called, then it resolves to that constant")
    void resolvesCanonicalNameToItself(OrderRejectionReason reason) {
        assertThat(OrderRejectionReason.fromWireCode(reason.name())).isEqualTo(reason);
    }

    @Test
    @DisplayName("Given the documented flujo alias MAX_LIVES_REACHED, when fromWireCode is called, then it resolves to LIFE_CAP_REACHED")
    void resolvesAliasToLifeCapReached() {
        assertThat(OrderRejectionReason.fromWireCode("MAX_LIVES_REACHED"))
                .isEqualTo(OrderRejectionReason.LIFE_CAP_REACHED);
    }

    @Test
    @DisplayName("Given a padded, lowercase alias, when fromWireCode is called, then it still resolves to LIFE_CAP_REACHED")
    void resolvesAliasCaseAndPaddingTolerant() {
        assertThat(OrderRejectionReason.fromWireCode("  max_lives_reached  "))
                .isEqualTo(OrderRejectionReason.LIFE_CAP_REACHED);
    }

    @Test
    @DisplayName("Given a padded, lowercase canonical spelling, when fromWireCode is called, then it still resolves correctly")
    void resolvesCanonicalCaseAndPaddingTolerant() {
        assertThat(OrderRejectionReason.fromWireCode("  insufficient_funds  "))
                .isEqualTo(OrderRejectionReason.INSUFFICIENT_FUNDS);
    }

    @Test
    @DisplayName("Given the real Accounting contract alias INSUFFICIENT_BALANCE, when fromWireCode is called, "
            + "then it resolves to INSUFFICIENT_FUNDS")
    void resolvesInsufficientBalanceAliasToInsufficientFunds() {
        assertThat(OrderRejectionReason.fromWireCode("INSUFFICIENT_BALANCE"))
                .isEqualTo(OrderRejectionReason.INSUFFICIENT_FUNDS);
    }

    @ParameterizedTest(name = "wire code \"{0}\" falls back to PROVISION_FAILED")
    @ValueSource(strings = {"   ", "OUT_OF_STOCK", "SOME_FUTURE_REASON"})
    @DisplayName("US-142 fallback path: given a blank or unrecognized wire code, when fromWireCode is called, then it falls back to PROVISION_FAILED")
    void fallsBackToProvisionFailedForBlankOrUnknown(String wireCode) {
        assertThat(OrderRejectionReason.fromWireCode(wireCode)).isEqualTo(OrderRejectionReason.PROVISION_FAILED);
    }

    @Test
    @DisplayName("Given a null wire code, when fromWireCode is called, then it falls back to PROVISION_FAILED")
    void fallsBackToProvisionFailedForNull() {
        assertThat(OrderRejectionReason.fromWireCode(null)).isEqualTo(OrderRejectionReason.PROVISION_FAILED);
    }

    @ParameterizedTest(name = "Accounting reason \"{0}\" resolves to its typed constant")
    @ValueSource(strings = {
            "ACCOUNT_NOT_FOUND", "ACCOUNT_INACTIVE", "HOLD_ALREADY_EXISTS",
            "HOLD_NOT_FOUND", "INVALID_HOLD_STATE", "INVALID_AMOUNT",
            "INVALID_ORDER_TYPE", "INVALID_TTL", "MALFORMED_COMMAND"
    })
    @DisplayName("Given each of the 9 new Accounting reasons, when fromWireCode is called, then it resolves")
    void resolvesAccountingContractReasons(String wireCode) {
        OrderRejectionReason expected = OrderRejectionReason.valueOf(wireCode);
        assertThat(OrderRejectionReason.fromWireCode(wireCode)).isEqualTo(expected);
    }

    @Test
    @DisplayName("Given the rejection-reason vocabulary, when its constants are inspected, then exactly thirteen exist")
    void hasExactlyThirteenConstants() {
        assertThat(OrderRejectionReason.values()).hasSize(13);
    }

    @ParameterizedTest(name = "AI credit alias \"{0}\" resolves to AI_CREDITS_UNAVAILABLE")
    @ValueSource(strings = {"CAPACITY_POOL_CLOSED", "INSUFFICIENT_CAPACITY", "capacity_pool_closed", "  insufficient_capacity  "})
    @DisplayName("Given capacity pool aliases, when fromWireCode is called, then it resolves to AI_CREDITS_UNAVAILABLE")
    void resolvesAiCreditsAliases(String wireCode) {
        assertThat(OrderRejectionReason.fromWireCode(wireCode)).isEqualTo(OrderRejectionReason.AI_CREDITS_UNAVAILABLE);
    }

    @Test
    @DisplayName("Given the same wire code passed by two different callers, when fromWireCode is called by each, then both resolve to the identical constant")
    void resolvesIdenticallyRegardlessOfCallerOrigin() {
        String wireCode = "INSUFFICIENT_FUNDS";

        OrderRejectionReason fromAsyncOrigin = OrderRejectionReason.fromWireCode(wireCode);
        OrderRejectionReason fromSyncOrigin = OrderRejectionReason.fromWireCode(wireCode);

        assertThat(fromAsyncOrigin).isEqualTo(fromSyncOrigin).isEqualTo(OrderRejectionReason.INSUFFICIENT_FUNDS);
    }
}
