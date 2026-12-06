package ar.edu.utn.frc.tup.p4.models.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link PurchaseFailureReason#of} (US-1051 T02): the
 * contract's table from an order's final state to the notice reason.
 */
class PurchaseFailureReasonTest {

    @Test
    @DisplayName("of: REJECTED_INSUFFICIENT_FUNDS maps to INSUFFICIENT_FUNDS")
    void of_shouldMapInsufficientFunds() {
        assertThat(PurchaseFailureReason.of(OrderStatus.REJECTED_INSUFFICIENT_FUNDS,
                OrderRejectionReason.INSUFFICIENT_FUNDS, null))
                .contains(PurchaseFailureReason.INSUFFICIENT_FUNDS);
    }

    @ParameterizedTest(name = "REJECTED({0}) -> {1}")
    @CsvSource({
        "LIFE_CAP_REACHED, LIFE_CAP_REACHED",
        "INSUFFICIENT_FUNDS, INSUFFICIENT_FUNDS",
        "ACCOUNT_NOT_FOUND, ACCOUNT_UNAVAILABLE",
        "ACCOUNT_INACTIVE, ACCOUNT_UNAVAILABLE",
        "HOLD_ALREADY_EXISTS, PROCESSING_ERROR",
        "HOLD_NOT_FOUND, PROCESSING_ERROR",
        "INVALID_HOLD_STATE, PROCESSING_ERROR",
        "INVALID_AMOUNT, PROCESSING_ERROR",
        "INVALID_ORDER_TYPE, PROCESSING_ERROR",
        "INVALID_TTL, PROCESSING_ERROR",
        "MALFORMED_COMMAND, PROCESSING_ERROR",
        "PROVISION_FAILED, PROCESSING_ERROR"
    })
    @DisplayName("of: REJECTED maps each recorded Accounting cause to its notice reason")
    void of_shouldMapEachRejectionReason(OrderRejectionReason rejection, PurchaseFailureReason expected) {
        assertThat(PurchaseFailureReason.of(OrderStatus.REJECTED, rejection, null)).contains(expected);
    }

    @Test
    @DisplayName("of: REJECTED without a recorded cause maps to PROCESSING_ERROR")
    void of_shouldMapRejectedWithoutCauseToProcessingError() {
        assertThat(PurchaseFailureReason.of(OrderStatus.REJECTED, null, null))
                .contains(PurchaseFailureReason.PROCESSING_ERROR);
    }

    @Test
    @DisplayName("of: EXPIRED maps to RESERVATION_EXPIRED")
    void of_shouldMapExpired() {
        assertThat(PurchaseFailureReason.of(OrderStatus.EXPIRED, null, null))
                .contains(PurchaseFailureReason.RESERVATION_EXPIRED);
    }

    @Test
    @DisplayName("of: CANCELLED(ITEM_PROVISION_FAILED) maps to ITEM_DELIVERY_FAILED")
    void of_shouldMapFailedDelivery() {
        assertThat(PurchaseFailureReason.of(OrderStatus.CANCELLED, null,
                OrderCancellationReason.ITEM_PROVISION_FAILED))
                .contains(PurchaseFailureReason.ITEM_DELIVERY_FAILED);
    }

    @Test
    @DisplayName("of: CANCELLED(HOLD_NOT_SETTLED) has no failure notice (Q-019)")
    void of_shouldBeEmpty_whenHoldNotSettled() {
        assertThat(PurchaseFailureReason.of(OrderStatus.CANCELLED, null,
                OrderCancellationReason.HOLD_NOT_SETTLED)).isEmpty();
    }

    @Test
    @DisplayName("of: CANCELLED(CANCELLED_BY_STUDENT) has no failure notice (US-9733)")
    void of_shouldBeEmpty_whenCancelledByStudent() {
        assertThat(PurchaseFailureReason.of(OrderStatus.CANCELLED, null,
                OrderCancellationReason.CANCELLED_BY_STUDENT)).isEmpty();
    }

    @Test
    @DisplayName("of: CANCELLED(CONFIRMATION_DEADLINE_EXCEEDED) maps to RESERVATION_EXPIRED (US-7697 T03)")
    void of_shouldMapConfirmationDeadlineExceededToReservationExpired() {
        assertThat(PurchaseFailureReason.of(OrderStatus.CANCELLED, null,
                OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED))
                .contains(PurchaseFailureReason.RESERVATION_EXPIRED);
    }

    @Test
    @DisplayName("of: CANCELLED with no recorded cause keeps mapping to ITEM_DELIVERY_FAILED")
    void of_shouldMapLegacyNullCauseToFailedDelivery() {
        assertThat(PurchaseFailureReason.of(OrderStatus.CANCELLED, null, null))
                .contains(PurchaseFailureReason.ITEM_DELIVERY_FAILED);
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"CREATED", "HOLD_REQUESTED", "HOLD_GRANTED",
        "ITEM_PROVISION_REQUESTED", "ITEM_PROVISIONED", "CONFIRMED", "PROCESSING"})
    @DisplayName("of: a non-failure status has no failure notice")
    void of_shouldBeEmpty_whenStatusIsNotAFailure(OrderStatus status) {
        assertThat(PurchaseFailureReason.of(status, null, null)).isEmpty();
    }

    @Test
    @DisplayName("of: a null status has no failure notice")
    void of_shouldBeEmpty_whenStatusIsNull() {
        assertThat(PurchaseFailureReason.of(null, null, null)).isEmpty();
    }
}
