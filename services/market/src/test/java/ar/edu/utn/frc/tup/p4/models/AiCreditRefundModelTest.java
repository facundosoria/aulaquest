package ar.edu.utn.frc.tup.p4.models;

import ar.edu.utn.frc.tup.p4.configs.AiCreditsProperties;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmResultDto;
import ar.edu.utn.frc.tup.p4.entities.AiCreditOrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditRefundStatus;
import ar.edu.utn.frc.tup.p4.services.impl.OrderConfirmationChargeAccess;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Value objects, settings and helpers added for tpi-market#375. */
@DisplayName("AI credits refund model")
class AiCreditRefundModelTest {

    @Nested
    @DisplayName("AiCreditCharge")
    class Charge {

        @Test
        @DisplayName("keeps the hold order id and the amount")
        void keepsValues() {
            AiCreditCharge charge = new AiCreditCharge("order-1", new BigDecimal("12.50"));

            assertThat(charge.holdOrderId()).isEqualTo("order-1");
            assertThat(charge.amount()).isEqualByComparingTo("12.50");
        }

        @ParameterizedTest(name = "order id \"{0}\" rejected")
        @NullAndEmptySource
        @ValueSource(strings = {"  "})
        @DisplayName("rejects a blank hold order id")
        void rejectsBlankOrderId(String orderId) {
            assertThatThrownBy(() -> new AiCreditCharge(orderId, BigDecimal.ONE))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @ParameterizedTest(name = "amount {0} rejected")
        @ValueSource(strings = {"0", "-1", "0.00"})
        @DisplayName("rejects a non-positive amount")
        void rejectsNonPositiveAmount(String amount) {
            assertThatThrownBy(() -> new AiCreditCharge("order-1", new BigDecimal(amount)))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("rejects a missing amount")
        void rejectsMissingAmount() {
            assertThatThrownBy(() -> new AiCreditCharge("order-1", null))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("of: builds the charge of a bid")
        void of_buildsCharge() {
            UUID holdOrderId = UUID.randomUUID();

            assertThat(AiCreditCharge.of(holdOrderId, new BigDecimal("40.00")))
                    .isEqualTo(new AiCreditCharge(holdOrderId.toString(), new BigDecimal("40.00")));
        }

        @Test
        @DisplayName("of: nothing without a hold order id")
        void of_withoutOrderId_isNull() {
            assertThat(AiCreditCharge.of(null, BigDecimal.TEN)).isNull();
        }

        @ParameterizedTest(name = "of: amount {0} gives nothing")
        @ValueSource(strings = {"0", "-5"})
        @DisplayName("of: nothing with a non-positive amount")
        void of_nonPositiveAmount_isNull(String amount) {
            assertThat(AiCreditCharge.of(UUID.randomUUID(), new BigDecimal(amount))).isNull();
        }

        @Test
        @DisplayName("of: nothing without an amount")
        void of_withoutAmount_isNull() {
            assertThat(AiCreditCharge.of(UUID.randomUUID(), null)).isNull();
        }
    }

    @Nested
    @DisplayName("AiCreditsProperties")
    class Properties {

        @Test
        @DisplayName("defaults: 72 h blocked window, 1 h max gap, refund off, 1 h reply timeout")
        void defaults() {
            AiCreditsProperties properties = new AiCreditsProperties();

            assertThat(properties.getRetry().getDeliveryBlockedWindow()).isEqualTo(Duration.ofHours(72));
            assertThat(properties.getRetry().getDeliveryBlockedMaxDelay()).isEqualTo(Duration.ofHours(1));
            assertThat(properties.isRefundEnabled()).isFalse();
            assertThat(properties.getRefund().getReplyTimeout()).isEqualTo(Duration.ofHours(1));
        }

        @Test
        @DisplayName("isRefundEnabled follows the refund flag")
        void refundFlag() {
            AiCreditsProperties properties = new AiCreditsProperties();
            properties.getRefund().setEnabled(true);

            assertThat(properties.isRefundEnabled()).isTrue();
        }

        @Test
        @DisplayName("isRefundEnabled is false without refund settings")
        void refundFlag_withoutSettings() {
            AiCreditsProperties properties = new AiCreditsProperties();
            properties.setRefund(null);

            assertThat(properties.isRefundEnabled()).isFalse();
        }
    }

    @Nested
    @DisplayName("AiCreditOrderEntity.isRefundInProgressOrDone")
    class EntityGuard {

        @ParameterizedTest(name = "{0}: in progress or done")
        @EnumSource(value = AiCreditRefundStatus.class, names = {"REQUESTED", "REFUNDED"})
        @DisplayName("requested and refunded block deliveries")
        void requestedOrRefunded(AiCreditRefundStatus status) {
            assertThat(AiCreditOrderEntity.builder().refundStatus(status).build().isRefundInProgressOrDone()).isTrue();
        }

        @ParameterizedTest(name = "{0}: not in progress")
        @EnumSource(value = AiCreditRefundStatus.class, names = {"CLOSURE_REQUIRED", "REJECTED"})
        @DisplayName("closure required and rejected do not")
        void otherStates(AiCreditRefundStatus status) {
            assertThat(AiCreditOrderEntity.builder().refundStatus(status).build().isRefundInProgressOrDone())
                    .isFalse();
        }

        @Test
        @DisplayName("no refund state does not")
        void noState() {
            assertThat(AiCreditOrderEntity.builder().build().isRefundInProgressOrDone()).isFalse();
        }
    }

    @Nested
    @DisplayName("OrderConfirmationServiceImpl.chargeOf")
    class ChargeOfConfirmedOrder {

        private final UUID orderRef = UUID.fromString("c73e1c66-419b-4b21-b0db-6e65b7f1165d");

        private OrderEntity order(BigDecimal appliedPrice) {
            OrderEntity order = new OrderEntity();
            order.setId(7L);
            order.setOrderRef(orderRef);
            order.setAppliedPrice(appliedPrice);
            return order;
        }

        @Test
        @DisplayName("uses the debit Accounting reported, with the order reference")
        void usesReportedDebit() {
            AiCreditCharge charge = OrderConfirmationChargeAccess.chargeOf(order(new BigDecimal("300.00")),
                    new BankHoldConfirmResultDto.Confirmed(new BigDecimal("280.00")));

            assertThat(charge).isEqualTo(new AiCreditCharge(orderRef.toString(), new BigDecimal("280.00")));
        }

        @Test
        @DisplayName("falls back to the applied price when no debit is reported")
        void fallsBackToAppliedPrice() {
            AiCreditCharge charge = OrderConfirmationChargeAccess.chargeOf(order(new BigDecimal("300.00")),
                    new BankHoldConfirmResultDto.Confirmed(null));

            assertThat(charge.amount()).isEqualByComparingTo("300.00");
        }

        @Test
        @DisplayName("falls back to the applied price when the reported debit is not positive")
        void fallsBackOnZeroDebit() {
            AiCreditCharge charge = OrderConfirmationChargeAccess.chargeOf(order(new BigDecimal("300.00")),
                    new BankHoldConfirmResultDto.Confirmed(BigDecimal.ZERO));

            assertThat(charge.amount()).isEqualByComparingTo("300.00");
        }

        @Test
        @DisplayName("falls back to the applied price without a confirmation")
        void fallsBackWithoutConfirmation() {
            AiCreditCharge charge = OrderConfirmationChargeAccess.chargeOf(order(new BigDecimal("300.00")), null);

            assertThat(charge.amount()).isEqualByComparingTo("300.00");
        }

        @Test
        @DisplayName("nothing when no positive amount is known")
        void nothingWithoutAmount() {
            assertThat(OrderConfirmationChargeAccess.chargeOf(order(null),
                    new BankHoldConfirmResultDto.Confirmed(null))).isNull();
        }

        @Test
        @DisplayName("an order without reference uses its numeric id, as its hold did")
        void orderWithoutReference_usesNumericId() {
            OrderEntity order = order(new BigDecimal("10.00"));
            order.setOrderRef(null);

            assertThat(OrderConfirmationChargeAccess.chargeOf(order, null).holdOrderId()).isEqualTo("7");
        }
    }
}
