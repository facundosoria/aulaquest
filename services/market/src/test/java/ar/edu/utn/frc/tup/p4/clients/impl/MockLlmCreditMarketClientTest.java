package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.dtos.llm.LlmOrderClosureConstants;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmOrderClosureRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmOrderClosureResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmOrderDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmPoolDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmReserveRequestDto;
import ar.edu.utn.frc.tup.p4.exceptions.LlmCreditMarketException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link MockLlmCreditMarketClient}.
 */
class MockLlmCreditMarketClientTest {

    private static final UUID ORG_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String COHORT_ID = "cohort-100";
    private static final String OFFER_REF = "10";
    private static final int CREDITS_QTY = 100_000;

    private MockLlmCreditMarketClient client;

    @BeforeEach
    void setUp() {
        client = new MockLlmCreditMarketClient();
    }

    @Test
    @DisplayName("linkPool provisions 1,000,000 capacity and calculates available packages")
    void linkPool_provisionsPoolCorrectly() {
        LlmPoolDto pool = client.linkPool(ORG_ID, COHORT_ID, OFFER_REF, CREDITS_QTY);

        assertThat(pool).isNotNull();
        assertThat(pool.allocatedCredits()).isEqualTo(1_000_000L);
        assertThat(pool.availableCredits()).isEqualTo(1_000_000L);
        assertThat(pool.reservedCredits()).isZero();
        assertThat(pool.deliveredCredits()).isZero();
        assertThat(pool.packageCredits()).isEqualTo(CREDITS_QTY);
        assertThat(pool.packagesAvailable()).isEqualTo(10);
        assertThat(pool.state()).isEqualTo("OPEN");
        assertThat(pool.creditsPolicy()).isEqualTo("CREDITS_V1");
        assertThat(pool.contractVersion()).isEqualTo("b8-candidate-1");
    }

    @Test
    @DisplayName("getPool returns existing pool or throws capacity_pool_not_found")
    void getPool_foundAndNotFound() {
        LlmPoolDto pool = client.linkPool(ORG_ID, COHORT_ID, OFFER_REF, CREDITS_QTY);

        LlmPoolDto fetched = client.getPool(ORG_ID, COHORT_ID, pool.capacityPoolId());
        assertThat(fetched.capacityPoolId()).isEqualTo(pool.capacityPoolId());

        UUID unknownId = UUID.randomUUID();
        assertThatThrownBy(() -> client.getPool(ORG_ID, COHORT_ID, unknownId))
                .isInstanceOf(LlmCreditMarketException.class)
                .satisfies(ex -> {
                    LlmCreditMarketException e = (LlmCreditMarketException) ex;
                    assertThat(e.getCode()).isEqualTo("capacity_pool_not_found");
                    assertThat(e.getHttpStatus()).isEqualTo(404);
                    assertThat(e.isRetryable()).isFalse();
                });
    }

    @Test
    @DisplayName("reserve succeeds when capacity is available and updates pool balances")
    void reserve_successWhenCapacityAvailable() {
        LlmPoolDto pool = client.linkPool(ORG_ID, COHORT_ID, OFFER_REF, CREDITS_QTY);
        UUID orderId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        LlmReserveRequestDto request = new LlmReserveRequestDto(
                ORG_ID, COHORT_ID, OFFER_REF, pool.capacityPoolId(), studentId, CREDITS_QTY);

        LlmOrderDto order = client.reserve(orderId, request);

        assertThat(order).isNotNull();
        assertThat(order.orderId()).isEqualTo(orderId);
        assertThat(order.reservationStatus()).isEqualTo("RESERVED");
        assertThat(order.reservationId()).isNotNull();
        assertThat(order.rejectionCode()).isNull();

        LlmPoolDto updatedPool = client.getPool(ORG_ID, COHORT_ID, pool.capacityPoolId());
        assertThat(updatedPool.availableCredits()).isEqualTo(900_000L);
        assertThat(updatedPool.reservedCredits()).isEqualTo(100_000L);
    }

    @Test
    @DisplayName("reserve is idempotent when called with identical parameters for same orderId")
    void reserve_idempotent() {
        LlmPoolDto pool = client.linkPool(ORG_ID, COHORT_ID, OFFER_REF, CREDITS_QTY);
        UUID orderId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        LlmReserveRequestDto request = new LlmReserveRequestDto(
                ORG_ID, COHORT_ID, OFFER_REF, pool.capacityPoolId(), studentId, CREDITS_QTY);

        LlmOrderDto first = client.reserve(orderId, request);
        LlmOrderDto second = client.reserve(orderId, request);

        assertThat(second).isEqualTo(first);
        LlmPoolDto updatedPool = client.getPool(ORG_ID, COHORT_ID, pool.capacityPoolId());
        assertThat(updatedPool.availableCredits()).isEqualTo(900_000L);
    }

    @Test
    @DisplayName("reserve throws idempotency_conflict when called with different parameters for same orderId")
    void reserve_idempotencyConflict() {
        LlmPoolDto pool = client.linkPool(ORG_ID, COHORT_ID, OFFER_REF, CREDITS_QTY);
        UUID orderId = UUID.randomUUID();
        UUID student1 = UUID.randomUUID();
        UUID student2 = UUID.randomUUID();
        LlmReserveRequestDto request1 = new LlmReserveRequestDto(
                ORG_ID, COHORT_ID, OFFER_REF, pool.capacityPoolId(), student1, CREDITS_QTY);
        LlmReserveRequestDto request2 = new LlmReserveRequestDto(
                ORG_ID, COHORT_ID, OFFER_REF, pool.capacityPoolId(), student2, CREDITS_QTY);

        client.reserve(orderId, request1);

        assertThatThrownBy(() -> client.reserve(orderId, request2))
                .isInstanceOf(LlmCreditMarketException.class)
                .satisfies(ex -> {
                    LlmCreditMarketException e = (LlmCreditMarketException) ex;
                    assertThat(e.getCode()).isEqualTo("idempotency_conflict");
                    assertThat(e.getHttpStatus()).isEqualTo(409);
                });
    }

    @Test
    @DisplayName("reserve rejects with INSUFFICIENT_CAPACITY when available credits are lower than requested")
    void reserve_rejectedDueToCapacity() {
        LlmPoolDto pool = client.linkPool(ORG_ID, COHORT_ID, OFFER_REF, CREDITS_QTY);
        UUID orderId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        // Request more than 1,000,000 available
        LlmReserveRequestDto request = new LlmReserveRequestDto(
                ORG_ID, COHORT_ID, OFFER_REF, pool.capacityPoolId(), studentId, 1_500_000);

        LlmOrderDto order = client.reserve(orderId, request);

        assertThat(order.reservationStatus()).isEqualTo("RESERVED".equals(order.reservationStatus()) ? "RESERVED" : "REJECTED");
        assertThat(order.reservationStatus()).isEqualTo("REJECTED");
        assertThat(order.rejectionCode()).isEqualTo("INSUFFICIENT_CAPACITY");
        assertThat(order.reservationId()).isNull();

        LlmPoolDto poolAfter = client.getPool(ORG_ID, COHORT_ID, pool.capacityPoolId());
        assertThat(poolAfter.availableCredits()).isEqualTo(1_000_000L);
        assertThat(poolAfter.reservedCredits()).isZero();
    }

    @Test
    @DisplayName("reserve throws capacity_pool_closed when pool has been closed")
    void reserve_poolClosed() {
        LlmPoolDto pool = client.linkPool(ORG_ID, COHORT_ID, OFFER_REF, CREDITS_QTY);
        client.requestClosure(ORG_ID, COHORT_ID, pool.capacityPoolId());

        UUID orderId = UUID.randomUUID();
        LlmReserveRequestDto request = new LlmReserveRequestDto(
                ORG_ID, COHORT_ID, OFFER_REF, pool.capacityPoolId(), UUID.randomUUID(), CREDITS_QTY);

        assertThatThrownBy(() -> client.reserve(orderId, request))
                .isInstanceOf(LlmCreditMarketException.class)
                .satisfies(ex -> {
                    LlmCreditMarketException e = (LlmCreditMarketException) ex;
                    assertThat(e.getCode()).isEqualTo("capacity_pool_closed");
                    assertThat(e.getHttpStatus()).isEqualTo(409);
                });
    }

    @Test
    @DisplayName("getOrder returns Optional.empty when order is not found, or Optional.of when found")
    void getOrder_foundAndNotFound() {
        LlmPoolDto pool = client.linkPool(ORG_ID, COHORT_ID, OFFER_REF, CREDITS_QTY);
        UUID orderId = UUID.randomUUID();

        Optional<LlmOrderDto> missing = client.getOrder(ORG_ID, COHORT_ID, orderId);
        assertThat(missing).isEmpty();

        LlmReserveRequestDto req = new LlmReserveRequestDto(
                ORG_ID, COHORT_ID, OFFER_REF, pool.capacityPoolId(), UUID.randomUUID(), CREDITS_QTY);
        client.reserve(orderId, req);

        Optional<LlmOrderDto> found = client.getOrder(ORG_ID, COHORT_ID, orderId);
        assertThat(found).isPresent();
        assertThat(found.get().orderId()).isEqualTo(orderId);
    }

    @Test
    @DisplayName("deliver moves reservation to delivered and populates delivery block")
    void deliver_successAndIdempotent() {
        LlmPoolDto pool = client.linkPool(ORG_ID, COHORT_ID, OFFER_REF, CREDITS_QTY);
        UUID orderId = UUID.randomUUID();
        LlmReserveRequestDto req = new LlmReserveRequestDto(
                ORG_ID, COHORT_ID, OFFER_REF, pool.capacityPoolId(), UUID.randomUUID(), CREDITS_QTY);
        LlmOrderDto reserved = client.reserve(orderId, req);

        String holdId = "hold-123";
        LlmOrderDto delivered = client.deliver(ORG_ID, COHORT_ID, orderId, reserved.reservationId(), holdId);

        assertThat(delivered.reservationStatus()).isEqualTo("DELIVERED");
        assertThat(delivered.deliveryStatus()).isEqualTo("DELIVERED");
        assertThat(delivered.delivery()).isNotNull();
        assertThat(delivered.delivery().creditsDelivered()).isEqualTo(CREDITS_QTY);

        LlmPoolDto poolAfter = client.getPool(ORG_ID, COHORT_ID, pool.capacityPoolId());
        assertThat(poolAfter.reservedCredits()).isZero();
        assertThat(poolAfter.deliveredCredits()).isEqualTo(CREDITS_QTY);

        // Repeat deliver is idempotent
        LlmOrderDto repeat = client.deliver(ORG_ID, COHORT_ID, orderId, reserved.reservationId(), holdId);
        assertThat(repeat).isEqualTo(delivered);
    }

    @Test
    @DisplayName("cancel releases reserved credits back to available credits")
    void cancel_releasesCredits() {
        LlmPoolDto pool = client.linkPool(ORG_ID, COHORT_ID, OFFER_REF, CREDITS_QTY);
        UUID orderId = UUID.randomUUID();
        LlmReserveRequestDto req = new LlmReserveRequestDto(
                ORG_ID, COHORT_ID, OFFER_REF, pool.capacityPoolId(), UUID.randomUUID(), CREDITS_QTY);
        LlmOrderDto reserved = client.reserve(orderId, req);

        LlmOrderDto cancelled = client.cancel(ORG_ID, COHORT_ID, orderId, reserved.reservationId(), "hold-1");

        assertThat(cancelled.reservationStatus()).isEqualTo("CANCELLED");
        LlmPoolDto poolAfter = client.getPool(ORG_ID, COHORT_ID, pool.capacityPoolId());
        assertThat(poolAfter.reservedCredits()).isZero();
        assertThat(poolAfter.availableCredits()).isEqualTo(1_000_000L);

        // Cancelling an already delivered order throws already_delivered
        UUID orderId2 = UUID.randomUUID();
        LlmOrderDto reserved2 = client.reserve(orderId2, new LlmReserveRequestDto(
                ORG_ID, COHORT_ID, OFFER_REF, pool.capacityPoolId(), UUID.randomUUID(), CREDITS_QTY));
        client.deliver(ORG_ID, COHORT_ID, orderId2, reserved2.reservationId(), "hold-2");

        assertThatThrownBy(() -> client.cancel(ORG_ID, COHORT_ID, orderId2, reserved2.reservationId(), "hold-2"))
                .isInstanceOf(LlmCreditMarketException.class)
                .satisfies(ex -> {
                    LlmCreditMarketException e = (LlmCreditMarketException) ex;
                    assertThat(e.getCode()).isEqualTo("already_delivered");
                    assertThat(e.getHttpStatus()).isEqualTo(409);
                });
    }

    @Test
    @DisplayName("requestClosure marks pool CLOSING or CLOSED and releases available credits")
    void requestClosure_releasesCredits() {
        LlmPoolDto pool = client.linkPool(ORG_ID, COHORT_ID, OFFER_REF, CREDITS_QTY);
        LlmPoolDto closed = client.requestClosure(ORG_ID, COHORT_ID, pool.capacityPoolId());

        assertThat(closed.state()).isEqualTo("CLOSED");
        assertThat(closed.availableCredits()).isZero();
        assertThat(closed.releasedCredits()).isEqualTo(1_000_000L);
    }

    @Test
    @DisplayName("closeOrder closes reserved order, releases reserved credits, and returns CLOSED_UNDELIVERED")
    void closeOrder_success() {
        LlmPoolDto pool = client.linkPool(ORG_ID, COHORT_ID, OFFER_REF, CREDITS_QTY);
        UUID orderId = UUID.randomUUID();
        LlmReserveRequestDto req = new LlmReserveRequestDto(
                ORG_ID, COHORT_ID, OFFER_REF, pool.capacityPoolId(), UUID.randomUUID(), CREDITS_QTY);
        LlmOrderDto reserved = client.reserve(orderId, req);

        LlmOrderClosureRequestDto request = new LlmOrderClosureRequestDto(
                "hold-closure-1", LlmOrderClosureConstants.REASON_DELIVERY_BLOCKED_TIMEOUT);
        LlmOrderClosureResponseDto closed = client.closeOrder(ORG_ID, orderId, request);

        assertThat(closed).isNotNull();
        assertThat(closed.orderId()).isEqualTo(orderId);
        assertThat(closed.reservationId()).isEqualTo(reserved.reservationId());
        assertThat(closed.state()).isEqualTo(LlmOrderClosureConstants.STATE_CLOSED_UNDELIVERED);
        assertThat(closed.closedAt()).isNotNull();

        LlmPoolDto poolAfter = client.getPool(ORG_ID, COHORT_ID, pool.capacityPoolId());
        assertThat(poolAfter.reservedCredits()).isZero();
        assertThat(poolAfter.availableCredits()).isEqualTo(1_000_000L);
    }

    @Test
    @DisplayName("closeOrder is idempotent and returns identical response on repeat")
    void closeOrder_idempotent() {
        LlmPoolDto pool = client.linkPool(ORG_ID, COHORT_ID, OFFER_REF, CREDITS_QTY);
        UUID orderId = UUID.randomUUID();
        LlmReserveRequestDto req = new LlmReserveRequestDto(
                ORG_ID, COHORT_ID, OFFER_REF, pool.capacityPoolId(), UUID.randomUUID(), CREDITS_QTY);
        client.reserve(orderId, req);

        LlmOrderClosureRequestDto request = new LlmOrderClosureRequestDto(
                "hold-closure-1", LlmOrderClosureConstants.REASON_DELIVERY_BLOCKED_TIMEOUT);
        LlmOrderClosureResponseDto first = client.closeOrder(ORG_ID, orderId, request);
        LlmOrderClosureResponseDto second = client.closeOrder(ORG_ID, orderId, request);

        assertThat(first).isEqualTo(second);
    }

    @Test
    @DisplayName("closeOrder throws 409 order_already_delivered when order was delivered")
    void closeOrder_orderAlreadyDelivered_throws409() {
        LlmPoolDto pool = client.linkPool(ORG_ID, COHORT_ID, OFFER_REF, CREDITS_QTY);
        UUID orderId = UUID.randomUUID();
        LlmReserveRequestDto req = new LlmReserveRequestDto(
                ORG_ID, COHORT_ID, OFFER_REF, pool.capacityPoolId(), UUID.randomUUID(), CREDITS_QTY);
        LlmOrderDto reserved = client.reserve(orderId, req);
        client.deliver(ORG_ID, COHORT_ID, orderId, reserved.reservationId(), "hold-1");

        LlmOrderClosureRequestDto request = new LlmOrderClosureRequestDto(
                "hold-1", LlmOrderClosureConstants.REASON_DELIVERY_BLOCKED_TIMEOUT);

        assertThatThrownBy(() -> client.closeOrder(ORG_ID, orderId, request))
                .isInstanceOf(LlmCreditMarketException.class)
                .satisfies(ex -> {
                    LlmCreditMarketException e = (LlmCreditMarketException) ex;
                    assertThat(e.getCode()).isEqualTo(LlmOrderClosureConstants.CODE_ORDER_ALREADY_DELIVERED);
                    assertThat(e.getHttpStatus()).isEqualTo(409);
                    assertThat(e.isRetryable()).isFalse();
                });
    }

    @Test
    @DisplayName("closeOrder throws 404 order_not_found when order does not exist")
    void closeOrder_orderNotFound_throws404() {
        UUID unknownOrderId = UUID.randomUUID();
        LlmOrderClosureRequestDto request = new LlmOrderClosureRequestDto(
                "hold-1", LlmOrderClosureConstants.REASON_DELIVERY_BLOCKED_TIMEOUT);

        assertThatThrownBy(() -> client.closeOrder(ORG_ID, unknownOrderId, request))
                .isInstanceOf(LlmCreditMarketException.class)
                .satisfies(ex -> {
                    LlmCreditMarketException e = (LlmCreditMarketException) ex;
                    assertThat(e.getCode()).isEqualTo("order_not_found");
                    assertThat(e.getHttpStatus()).isEqualTo(404);
                    assertThat(e.isRetryable()).isFalse();
                });
    }
}
