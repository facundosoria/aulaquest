package ar.edu.utn.frc.tup.p4.services.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("PurchaseReviewMetrics: revoke failure reason normalization")
class PurchaseReviewMetricsNormalizationTest {

    @Test
    @DisplayName("short codes are kept, trimmed and upper-cased")
    void normalizeRevokeFailedReason_keepsShortCodes() {
        assertThat(PurchaseReviewMetrics.normalizeRevokeFailedReason("  user_not_found "))
                .isEqualTo("USER_NOT_FOUND");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "User not found in Accounting", "id=42;reason=x", "ÑANDÚ"})
    @DisplayName("blank or free-text reasons collapse into UNKNOWN")
    void normalizeRevokeFailedReason_collapsesFreeText(String reason) {
        assertThat(PurchaseReviewMetrics.normalizeRevokeFailedReason(reason))
                .isEqualTo(PurchaseReviewMetrics.REVOKE_REASON_UNKNOWN);
    }

    @Test
    @DisplayName("codes longer than the limit collapse into UNKNOWN")
    void normalizeRevokeFailedReason_collapsesTooLongCodes() {
        String tooLong = "A".repeat(PurchaseReviewMetrics.REVOKE_REASON_MAX_LENGTH + 1);

        assertThat(PurchaseReviewMetrics.normalizeRevokeFailedReason(tooLong))
                .isEqualTo(PurchaseReviewMetrics.REVOKE_REASON_UNKNOWN);
    }
}
