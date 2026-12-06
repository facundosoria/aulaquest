package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldConfirmRequest;
import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldCreateRequest;
import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link MockOrderHoldSyncClient}.
 */
class MockOrderHoldSyncClientTest {

    private MockBankBalances balances;
    private MockOrderHoldSyncClient client;

    @BeforeEach
    void setUp() {
        MessagingProperties properties = new MessagingProperties();
        properties.getMock().getBank().setDefaultBalance(new BigDecimal("1000"));
        properties.getMock().getBank().setBalances(Map.of("student-broke:course-1", new BigDecimal("10")));
        balances = new MockBankBalances(properties);
        client = new MockOrderHoldSyncClient(balances);
    }

    @Test
    @DisplayName("grants hold when funds are sufficient and balance is updated")
    void createHold_shouldGrantHold_whenBalanceIsSufficient() {
        UUID orderId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        OrderHoldCreateRequest request = new OrderHoldCreateRequest(
                orgId, "course-1", UUID.randomUUID(), "student-1", orderId, "DIRECT_PURCHASE",
                new BigDecimal("150"), "offer-1", null
        );

        OrderHoldResult result = client.createHold(request);

        assertThat(result).isInstanceOf(OrderHoldResult.Granted.class);
        OrderHoldResult.Granted granted = (OrderHoldResult.Granted) result;
        assertThat(granted.holdId()).isNotNull();
        assertThat(granted.amount()).isEqualByComparingTo(new BigDecimal("150"));
        assertThat(granted.expiresAt()).isNotNull();

        assertThat(balances.balanceOf("student-1", "course-1")).contains(new BigDecimal("850"));
    }

    @Test
    @DisplayName("rejects hold when configured balance is insufficient")
    void createHold_shouldReject_whenBalanceIsInsufficient() {
        UUID orderId = UUID.randomUUID();
        OrderHoldCreateRequest request = new OrderHoldCreateRequest(
                UUID.randomUUID(), "course-1", UUID.randomUUID(), "student-broke", orderId,
                "DIRECT_PURCHASE", new BigDecimal("50"), "offer-1", null
        );

        OrderHoldResult result = client.createHold(request);

        assertThat(result).isInstanceOf(OrderHoldResult.Rejected.class);
        OrderHoldResult.Rejected rejected = (OrderHoldResult.Rejected) result;
        assertThat(rejected.reason()).isEqualTo("INSUFFICIENT_BALANCE");
    }

    @Test
    @DisplayName("simulates insufficient funds sentinel")
    void createHold_shouldReject_whenInsufficientFundsSentinel() {
        UUID orderId = UUID.randomUUID();
        OrderHoldCreateRequest request = new OrderHoldCreateRequest(
                UUID.randomUUID(), "course-1", UUID.randomUUID(),
                MockOrderHoldSyncClient.INSUFFICIENT_FUNDS_STUDENT_ID, orderId,
                "DIRECT_PURCHASE", new BigDecimal("50"), "offer-1", null
        );

        OrderHoldResult result = client.createHold(request);

        assertThat(result).isInstanceOf(OrderHoldResult.Rejected.class);
        OrderHoldResult.Rejected rejected = (OrderHoldResult.Rejected) result;
        assertThat(rejected.reason()).isEqualTo("INSUFFICIENT_BALANCE");
    }

    @Test
    @DisplayName("simulates no account sentinel")
    void createHold_shouldReject_whenNoAccountSentinel() {
        UUID orderId = UUID.randomUUID();
        OrderHoldCreateRequest request = new OrderHoldCreateRequest(
                UUID.randomUUID(), "course-1", UUID.randomUUID(),
                MockOrderHoldSyncClient.NO_ACCOUNT_STUDENT_ID, orderId,
                "DIRECT_PURCHASE", new BigDecimal("50"), "offer-1", null
        );

        OrderHoldResult result = client.createHold(request);

        assertThat(result).isInstanceOf(OrderHoldResult.Rejected.class);
        OrderHoldResult.Rejected rejected = (OrderHoldResult.Rejected) result;
        assertThat(rejected.reason()).isEqualTo("ACCOUNT_NOT_FOUND");
    }

    @Test
    @DisplayName("simulates unknown rejection sentinel")
    void createHold_shouldReject_whenUnknownRejectionSentinel() {
        UUID orderId = UUID.randomUUID();
        OrderHoldCreateRequest request = new OrderHoldCreateRequest(
                UUID.randomUUID(), "course-1", UUID.randomUUID(),
                MockOrderHoldSyncClient.UNKNOWN_REJECTION_STUDENT_ID, orderId,
                "DIRECT_PURCHASE", new BigDecimal("50"), "offer-1", null
        );

        OrderHoldResult result = client.createHold(request);

        assertThat(result).isInstanceOf(OrderHoldResult.Rejected.class);
        OrderHoldResult.Rejected rejected = (OrderHoldResult.Rejected) result;
        assertThat(rejected.reason()).isEqualTo("ACCOUNT_FROZEN");
    }

    @Test
    @DisplayName("simulates bank timeout sentinel")
    void createHold_shouldReturnUnknown_whenBankTimeoutSentinel() {
        UUID orderId = UUID.randomUUID();
        OrderHoldCreateRequest request = new OrderHoldCreateRequest(
                UUID.randomUUID(), "course-1", UUID.randomUUID(),
                MockOrderHoldSyncClient.BANK_TIMEOUT_STUDENT_ID, orderId,
                "DIRECT_PURCHASE", new BigDecimal("50"), "offer-1", null
        );

        OrderHoldResult result = client.createHold(request);

        assertThat(result).isInstanceOf(OrderHoldResult.Unknown.class);
    }

    @Test
    @DisplayName("rejects non-positive amount")
    void createHold_shouldReject_whenAmountIsNonPositive() {
        UUID orderId = UUID.randomUUID();
        OrderHoldCreateRequest request = new OrderHoldCreateRequest(
                UUID.randomUUID(), "course-1", UUID.randomUUID(), "student-1", orderId,
                "DIRECT_PURCHASE", BigDecimal.ZERO, "offer-1", null
        );

        OrderHoldResult result = client.createHold(request);

        assertThat(result).isInstanceOf(OrderHoldResult.Rejected.class);
        OrderHoldResult.Rejected rejected = (OrderHoldResult.Rejected) result;
        assertThat(rejected.reason()).isEqualTo("INVALID_AMOUNT");
    }

    @Test
    @DisplayName("rejects non-direct purchase order type")
    void createHold_shouldReject_whenOrderTypeIsNotDirectPurchase() {
        UUID orderId = UUID.randomUUID();
        OrderHoldCreateRequest request = new OrderHoldCreateRequest(
                UUID.randomUUID(), "course-1", UUID.randomUUID(), "student-1", orderId,
                "AUCTION", new BigDecimal("50"), "offer-1", null
        );

        OrderHoldResult result = client.createHold(request);

        assertThat(result).isInstanceOf(OrderHoldResult.Rejected.class);
        OrderHoldResult.Rejected rejected = (OrderHoldResult.Rejected) result;
        assertThat(rejected.reason()).isEqualTo("INVALID_ORDER_TYPE");
    }

    @Test
    @DisplayName("replaying createHold returns exact same result")
    void createHold_shouldReturnSameResult_onReplay() {
        UUID orderId = UUID.randomUUID();
        OrderHoldCreateRequest request = new OrderHoldCreateRequest(
                UUID.randomUUID(), "course-1", UUID.randomUUID(), "student-1", orderId,
                "DIRECT_PURCHASE", new BigDecimal("100"), "offer-1", null
        );

        OrderHoldResult first = client.createHold(request);
        OrderHoldResult second = client.createHold(request);

        assertThat(first).isEqualTo(second);
        assertThat(balances.balanceOf("student-1", "course-1")).contains(new BigDecimal("900"));
    }

    @Test
    @DisplayName("confirms hold successfully and updates balance")
    void confirmHold_shouldConfirm_whenHoldExists() {
        UUID orderId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        OrderHoldCreateRequest createReq = new OrderHoldCreateRequest(
                orgId, "course-1", UUID.randomUUID(), "student-1", orderId,
                "DIRECT_PURCHASE", new BigDecimal("100"), "offer-1", null
        );
        OrderHoldResult.Granted granted = (OrderHoldResult.Granted) client.createHold(createReq);

        OrderHoldConfirmRequest confirmReq = new OrderHoldConfirmRequest(
                orgId, granted.holdId(), UUID.randomUUID(), "COMMITTED"
        );
        OrderHoldResult result = client.confirmHold(confirmReq);

        assertThat(result).isInstanceOf(OrderHoldResult.Confirmed.class);
        OrderHoldResult.Confirmed confirmed = (OrderHoldResult.Confirmed) result;
        assertThat(confirmed.holdId()).isEqualTo(granted.holdId());
        assertThat(confirmed.amount()).isEqualByComparingTo(new BigDecimal("100"));
    }

    @Test
    @DisplayName("simulates confirm timeout sentinel")
    void confirmHold_shouldReturnUnknown_whenConfirmUnavailableSentinel() {
        UUID orderId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        OrderHoldCreateRequest createReq = new OrderHoldCreateRequest(
                orgId, "course-1", UUID.randomUUID(),
                MockOrderHoldSyncClient.CONFIRM_UNAVAILABLE_STUDENT_ID, orderId,
                "DIRECT_PURCHASE", new BigDecimal("100"), "offer-1", null
        );
        OrderHoldResult.Granted granted = (OrderHoldResult.Granted) client.createHold(createReq);

        OrderHoldConfirmRequest confirmReq = new OrderHoldConfirmRequest(
                orgId, granted.holdId(), UUID.randomUUID(), "COMMITTED"
        );
        OrderHoldResult result = client.confirmHold(confirmReq);

        assertThat(result).isInstanceOf(OrderHoldResult.Unknown.class);
    }

    @Test
    @DisplayName("simulates confirm failed sentinel")
    void confirmHold_shouldReject_whenConfirmFailedSentinel() {
        UUID orderId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        OrderHoldCreateRequest createReq = new OrderHoldCreateRequest(
                orgId, "course-1", UUID.randomUUID(),
                MockOrderHoldSyncClient.CONFIRM_FAILED_STUDENT_ID, orderId,
                "DIRECT_PURCHASE", new BigDecimal("100"), "offer-1", null
        );
        OrderHoldResult.Granted granted = (OrderHoldResult.Granted) client.createHold(createReq);

        OrderHoldConfirmRequest confirmReq = new OrderHoldConfirmRequest(
                orgId, granted.holdId(), UUID.randomUUID(), "COMMITTED"
        );
        OrderHoldResult result = client.confirmHold(confirmReq);

        assertThat(result).isInstanceOf(OrderHoldResult.Rejected.class);
        OrderHoldResult.Rejected rejected = (OrderHoldResult.Rejected) result;
        assertThat(rejected.reason()).isEqualTo("INVALID_HOLD_STATE");
    }

    @Test
    @DisplayName("confirmHold returns HOLD_NOT_FOUND when hold does not exist")
    void confirmHold_shouldReject_whenHoldNotFound() {
        OrderHoldConfirmRequest confirmReq = new OrderHoldConfirmRequest(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "COMMITTED"
        );

        OrderHoldResult result = client.confirmHold(confirmReq);

        assertThat(result).isInstanceOf(OrderHoldResult.Rejected.class);
        OrderHoldResult.Rejected rejected = (OrderHoldResult.Rejected) result;
        assertThat(rejected.reason()).isEqualTo("HOLD_NOT_FOUND");
    }

    @Test
    @DisplayName("works without MockBankBalances collaborator")
    void client_shouldWorkWithoutMockBankBalances() {
        MockOrderHoldSyncClient standaloneClient = new MockOrderHoldSyncClient(null);
        UUID orderId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        OrderHoldCreateRequest createReq = new OrderHoldCreateRequest(
                orgId, "course-1", UUID.randomUUID(), "student-1", orderId,
                "DIRECT_PURCHASE", new BigDecimal("100"), "offer-1", null
        );

        OrderHoldResult result = standaloneClient.createHold(createReq);
        assertThat(result).isInstanceOf(OrderHoldResult.Granted.class);

        OrderHoldResult.Granted granted = (OrderHoldResult.Granted) result;
        OrderHoldConfirmRequest confirmReq = new OrderHoldConfirmRequest(
                orgId, granted.holdId(), UUID.randomUUID(), "COMMITTED"
        );
        OrderHoldResult confirmResult = standaloneClient.confirmHold(confirmReq);
        assertThat(confirmResult).isInstanceOf(OrderHoldResult.Confirmed.class);
    }
}
