package ar.edu.utn.frc.tup.p4.models.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class ItemCreditFailureReasonTest {

    @ParameterizedTest
    @CsvSource({"ACCOUNT_NOT_FOUND,ACCOUNT_NOT_FOUND", "order_revoked,ORDER_REVOKED",
        "' TECHNICAL_FAILURE ',TECHNICAL_FAILURE", "ORDER_ITEM_MISMATCH,ORDER_ITEM_MISMATCH"})
    @DisplayName("fromWireCode resolves Accounting's reasons, trimmed and case-insensitive")
    void resolvesKnownReasons(String wire, ItemCreditFailureReason expected) {
        assertThat(ItemCreditFailureReason.fromWireCode(wire)).isEqualTo(expected);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "INSUFFICIENT_INVENTORY", "UNRECOGNIZED"})
    @DisplayName("fromWireCode falls back to UNRECOGNIZED")
    void fallsBackToUnrecognized(String wire) {
        assertThat(ItemCreditFailureReason.fromWireCode(wire)).isEqualTo(ItemCreditFailureReason.UNRECOGNIZED);
    }

    @Test
    @DisplayName("Only TECHNICAL_FAILURE is retryable (tpi-market#427)")
    void onlyTechnicalFailureIsRetryable() {
        for (ItemCreditFailureReason reason : ItemCreditFailureReason.values()) {
            assertThat(reason.isRetryable()).as(reason.name())
                    .isEqualTo(reason == ItemCreditFailureReason.TECHNICAL_FAILURE);
        }
    }
}
