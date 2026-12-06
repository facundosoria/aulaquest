package ar.edu.utn.frc.tup.p4.models.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class LifeCreditRejectionReasonTest {

    @ParameterizedTest
    @CsvSource({"ACCOUNT_NOT_FOUND,ACCOUNT_NOT_FOUND", "account_inactive,ACCOUNT_INACTIVE", "' ACCOUNT_INACTIVE ',ACCOUNT_INACTIVE",
        "TECHNICAL_FAILURE,TECHNICAL_FAILURE"})
    @DisplayName("fromWireCode resolves Accounting's reasons, trimmed and case-insensitive")
    void resolvesKnownReasons(String wire, LifeCreditRejectionReason expected) {
        assertThat(LifeCreditRejectionReason.fromWireCode(wire)).isEqualTo(expected);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "INSUFFICIENT_BALANCE", "UNRECOGNIZED"})
    @DisplayName("fromWireCode falls back to UNRECOGNIZED")
    void fallsBackToUnrecognized(String wire) {
        assertThat(LifeCreditRejectionReason.fromWireCode(wire)).isEqualTo(LifeCreditRejectionReason.UNRECOGNIZED);
    }

    @Test
    @DisplayName("Only TECHNICAL_FAILURE is retryable (tpi-market#427)")
    void onlyTechnicalFailureIsRetryable() {
        for (LifeCreditRejectionReason reason : LifeCreditRejectionReason.values()) {
            assertThat(reason.isRetryable()).as(reason.name())
                    .isEqualTo(reason == LifeCreditRejectionReason.TECHNICAL_FAILURE);
        }
    }
}
