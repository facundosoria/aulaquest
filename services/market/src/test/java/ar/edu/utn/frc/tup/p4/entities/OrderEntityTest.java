package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.models.enums.OrderSettlementMark;
import ar.edu.utn.frc.tup.p4.models.enums.LifeCreditRejectionReason;
import ar.edu.utn.frc.tup.p4.exceptions.IllegalOrderStateTransitionException;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

class OrderEntityTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String STUDENT_ID = "STUDENT_501";

    private OrderEntity order;

    @BeforeEach
    void setUp() {
        LocalDateTime createdAt = LocalDateTime.now().minusMinutes(5);
        order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(1L)
                .appliedPrice(new BigDecimal("100.00"))
                .status(OrderStatus.CREATED)
                .idempotencyKey("idem-key-1")
                .createdAt(createdAt)
                .updatedAt(createdAt)
                .deleted(false)
                .build();
    }

    @Test
    @DisplayName("isChestPostChargePrize: only a chest order without an item type drew coins or XP (DEC-033, DEC-034)")
    void isChestPostChargePrize_shouldNeedAChestOrderWithoutItemType() {
        assertFalse(order.isChestPostChargePrize(), "a direct order without snapshot is a legacy order, not coins or XP");

        order.setOrderKind(OrderKind.CHEST);
        order.setOfferId(null);
        assertTrue(order.isChestPostChargePrize());

        order.setItemType(ItemType.LIFE);
        assertFalse(order.isChestPostChargePrize());
    }

    @Test
    @DisplayName("transitionTo assigns the target state and bumps updatedAt on a valid transition")
    void transitionTo_shouldAssignStateAndBumpUpdatedAt_whenTransitionIsValid() {
        LocalDateTime before = order.getUpdatedAt();

        order.transitionTo(OrderStatus.HOLD_REQUESTED);

        assertEquals(OrderStatus.HOLD_REQUESTED, order.getStatus());
        assertTrue(order.getUpdatedAt().isAfter(before));
    }

    @Test
    @DisplayName("transitionTo rejects a backward transition and leaves state and updatedAt untouched")
    void transitionTo_shouldThrowAndLeaveStateUntouched_whenTransitionIsBackward() {
        order.transitionTo(OrderStatus.HOLD_REQUESTED);
        order.transitionTo(OrderStatus.HOLD_GRANTED);
        LocalDateTime before = order.getUpdatedAt();

        IllegalOrderStateTransitionException ex = assertThrows(
                IllegalOrderStateTransitionException.class,
                () -> order.transitionTo(OrderStatus.CREATED)
        );

        assertEquals(OrderStatus.HOLD_GRANTED, order.getStatus());
        assertEquals(before, order.getUpdatedAt());
        assertTrue(ex.getMessage().contains("HOLD_GRANTED"));
        assertTrue(ex.getMessage().contains("CREATED"));
    }

    @Test
    @DisplayName("transitionTo rejects a step-skipping transition and leaves state and updatedAt untouched")
    void transitionTo_shouldThrowAndLeaveStateUntouched_whenTransitionSkipsSteps() {
        LocalDateTime before = order.getUpdatedAt();

        IllegalOrderStateTransitionException ex = assertThrows(
                IllegalOrderStateTransitionException.class,
                () -> order.transitionTo(OrderStatus.CONFIRMED)
        );

        assertEquals(OrderStatus.CREATED, order.getStatus());
        assertEquals(before, order.getUpdatedAt());
        assertTrue(ex.getMessage().contains("CREATED"));
        assertTrue(ex.getMessage().contains("CONFIRMED"));
    }

    @Test
    @DisplayName("transitionTo rejects a self-transition and leaves state and updatedAt untouched")
    void transitionTo_shouldThrowAndLeaveStateUntouched_whenTransitionIsSelf() {
        order.transitionTo(OrderStatus.HOLD_REQUESTED);
        LocalDateTime before = order.getUpdatedAt();

        IllegalOrderStateTransitionException ex = assertThrows(
                IllegalOrderStateTransitionException.class,
                () -> order.transitionTo(OrderStatus.HOLD_REQUESTED)
        );

        assertEquals(OrderStatus.HOLD_REQUESTED, order.getStatus());
        assertEquals(before, order.getUpdatedAt());
        assertTrue(ex.getMessage().contains("HOLD_REQUESTED"));
    }

    @Test
    @DisplayName("transitionTo rejects any target when the current status is null")
    void transitionTo_shouldThrow_whenCurrentStatusIsNull() {
        OrderEntity transientOrder = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(1L)
                .appliedPrice(new BigDecimal("100.00"))
                .idempotencyKey("idem-key-2")
                .build();

        IllegalOrderStateTransitionException ex = assertThrows(
                IllegalOrderStateTransitionException.class,
                () -> transientOrder.transitionTo(OrderStatus.CREATED)
        );

        assertTrue(ex.getMessage().contains("null"));
        assertTrue(ex.getMessage().contains("CREATED"));
    }

    @Test
    @DisplayName("prePersist sets createdAt, updatedAt and deleted defaults when they are null")
    void prePersist_shouldSetDefaults_whenAuditAndDeletedFieldsAreNull() {
        OrderEntity transientOrder = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(1L)
                .appliedPrice(new BigDecimal("100.00"))
                .status(OrderStatus.CREATED)
                .idempotencyKey("idem-key-3")
                .build();

        transientOrder.prePersist();

        assertNotNull(transientOrder.getCreatedAt());
        assertNotNull(transientOrder.getUpdatedAt());
        assertEquals(Boolean.FALSE, transientOrder.getDeleted());
    }

    @Test
    @DisplayName("prePersist truncates createdAt and updatedAt to microsecond precision, so a replay reads back the exact value")
    void prePersist_shouldTruncateCreatedAtAndUpdatedAtToMicroseconds() {
        OrderEntity transientOrder = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(1L)
                .appliedPrice(new BigDecimal("100.00"))
                .status(OrderStatus.CREATED)
                .idempotencyKey("idem-key-precision")
                .build();

        transientOrder.prePersist();

        assertEquals(0, transientOrder.getCreatedAt().getNano() % 1000,
                "createdAt must carry no sub-microsecond remainder, or a value re-read from the "
                        + "database (whose TIMESTAMP column only preserves microsecond precision) would "
                        + "never equal the in-memory value a same-request response was built from");
        assertEquals(0, transientOrder.getUpdatedAt().getNano() % 1000,
                "updatedAt must carry no sub-microsecond remainder, for the same reason as createdAt");
    }

    @Test
    @DisplayName("prePersist preserves createdAt, updatedAt and deleted when they are already set")
    void prePersist_shouldPreserveExistingValues_whenAuditAndDeletedFieldsAreAlreadySet() {
        LocalDateTime fixedCreatedAt = LocalDateTime.now().minusDays(1);
        LocalDateTime fixedUpdatedAt = LocalDateTime.now().minusHours(1);
        OrderEntity rehydratedOrder = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(1L)
                .appliedPrice(new BigDecimal("100.00"))
                .status(OrderStatus.CREATED)
                .idempotencyKey("idem-key-4")
                .createdAt(fixedCreatedAt)
                .updatedAt(fixedUpdatedAt)
                .deleted(true)
                .build();

        rehydratedOrder.prePersist();

        assertEquals(fixedCreatedAt, rehydratedOrder.getCreatedAt());
        assertEquals(fixedUpdatedAt, rehydratedOrder.getUpdatedAt());
        assertEquals(Boolean.TRUE, rehydratedOrder.getDeleted());
    }

    @Test
    @DisplayName("prePersist normalizes appliedPrice to scale 2 when it has fewer decimal digits")
    void prePersist_shouldNormalizeAppliedPriceScale_whenPriceHasFewerDecimals() {
        order.setAppliedPrice(new BigDecimal("100"));

        order.prePersist();

        assertEquals(0, order.getAppliedPrice().compareTo(new BigDecimal("100.00")));
        assertEquals(OrderEntity.PRICE_SCALE, order.getAppliedPrice().scale());
    }

    @Test
    @DisplayName("prePersist leaves appliedPrice null when it has not been assigned yet")
    void prePersist_shouldLeaveAppliedPriceNull_whenPriceIsNotAssigned() {
        OrderEntity transientOrder = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(1L)
                .status(OrderStatus.CREATED)
                .idempotencyKey("idem-key-5")
                .build();

        transientOrder.prePersist();

        assertNull(transientOrder.getAppliedPrice());
    }

    @Test
    @DisplayName("prePersist generates a random orderRef UUID when orderRef is null")
    void prePersist_shouldGenerateOrderRef_whenOrderRefIsNull() {
        OrderEntity transientOrder = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(1L)
                .status(OrderStatus.CREATED)
                .idempotencyKey("idem-key-ref")
                .build();

        transientOrder.prePersist();

        assertNotNull(transientOrder.getOrderRef());
    }

    @Test
    @DisplayName("prePersist preserves existing orderRef when already set")
    void prePersist_shouldPreserveExistingOrderRef_whenOrderRefIsAlreadySet() {
        UUID existingRef = UUID.randomUUID();
        OrderEntity transientOrder = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(1L)
                .orderRef(existingRef)
                .status(OrderStatus.CREATED)
                .idempotencyKey("idem-key-ref-2")
                .build();

        transientOrder.prePersist();

        assertEquals(existingRef, transientOrder.getOrderRef());
    }

    @Test
    @DisplayName("preUpdate bumps updatedAt and normalizes appliedPrice unconditionally")
    void preUpdate_shouldBumpUpdatedAtAndNormalizePrice_always() {
        LocalDateTime before = order.getUpdatedAt();
        order.setAppliedPrice(new BigDecimal("50"));

        order.preUpdate();

        assertTrue(order.getUpdatedAt().isAfter(before));
        assertEquals(0, order.getAppliedPrice().compareTo(new BigDecimal("50.00")));
    }

    @Test
    @DisplayName("preUpdate truncates updatedAt to microsecond precision, for the same reason as prePersist")
    void preUpdate_shouldTruncateUpdatedAtToMicroseconds() {
        order.preUpdate();

        assertEquals(0, order.getUpdatedAt().getNano() % 1000,
                "updatedAt must carry no sub-microsecond remainder, or a value re-read from the "
                        + "database would never equal the in-memory value after any state transition");
    }

    @Test
    @DisplayName("normalizePrice returns null when the input price is null")
    void normalizePrice_shouldReturnNull_whenPriceIsNull() {
        assertNull(OrderEntity.normalizePrice(null));
    }

    @Test
    @DisplayName("normalizePrice scales an integral price to two decimals")
    void normalizePrice_shouldScaleToTwoDecimals_whenPriceIsIntegral() {
        BigDecimal result = OrderEntity.normalizePrice(new BigDecimal("350"));

        assertEquals(0, result.compareTo(new BigDecimal("350.00")));
        assertEquals(OrderEntity.PRICE_SCALE, result.scale());
    }

    @Test
    @DisplayName("normalizePrice rounds HALF_UP when the price has more decimals than the scale")
    void normalizePrice_shouldRoundHalfUp_whenPriceHasExtraDecimals() {
        BigDecimal result = OrderEntity.normalizePrice(new BigDecimal("1.005"));

        assertEquals(0, result.compareTo(new BigDecimal("1.01")));
        assertEquals(OrderEntity.PRICE_SCALE, result.scale());
    }

    @Test
    @DisplayName("transitionTo rejects a bare CANCELLED target; cancel(reason) is the only writer")
    void transitionTo_shouldReject_whenTargetIsCancelled() {
        order.transitionTo(OrderStatus.HOLD_REQUESTED);
        order.transitionTo(OrderStatus.HOLD_GRANTED);
        order.transitionTo(OrderStatus.ITEM_PROVISION_REQUESTED);

        assertThrows(IllegalArgumentException.class, () -> order.transitionTo(OrderStatus.CANCELLED));
        assertEquals(OrderStatus.ITEM_PROVISION_REQUESTED, order.getStatus());
        assertNull(order.getCancellationReason());
    }

    @Test
    @DisplayName("cancel sets status to CANCELLED and persists the reason atomically")
    void cancel_shouldSetCancelledAndReason_whenTransitionIsValid() {
        order.transitionTo(OrderStatus.HOLD_REQUESTED);
        order.transitionTo(OrderStatus.HOLD_GRANTED);
        order.transitionTo(OrderStatus.ITEM_PROVISION_REQUESTED);

        order.cancel(OrderCancellationReason.ITEM_PROVISION_FAILED);

        assertEquals(OrderStatus.CANCELLED, order.getStatus());
        assertEquals(OrderCancellationReason.ITEM_PROVISION_FAILED, order.getCancellationReason());
    }

    @Test
    @DisplayName("cancel allows transition directly from HOLD_GRANTED")
    void cancel_shouldSucceed_whenDirectlyFromHoldGranted() {
        order.transitionTo(OrderStatus.HOLD_REQUESTED);
        order.transitionTo(OrderStatus.HOLD_GRANTED);

        order.cancel(OrderCancellationReason.CANCELLED_BY_STUDENT);

        assertEquals(OrderStatus.CANCELLED, order.getStatus());
        assertEquals(OrderCancellationReason.CANCELLED_BY_STUDENT, order.getCancellationReason());
    }

    @Test
    @DisplayName("cancel rejects a null reason and leaves status and reason untouched")
    void cancel_shouldThrow_whenReasonIsNull() {
        order.transitionTo(OrderStatus.HOLD_REQUESTED);

        assertThrows(IllegalArgumentException.class, () -> order.cancel(null));
        assertEquals(OrderStatus.HOLD_REQUESTED, order.getStatus());
        assertNull(order.getCancellationReason());
    }

    @Test
    @DisplayName("cancel from an invalid source state throws and leaves status and reason untouched")
    void cancel_shouldThrow_whenSourceStateCannotReachCancelled() {
        confirm(order);

        assertThrows(IllegalOrderStateTransitionException.class,
                () -> order.cancel(OrderCancellationReason.ITEM_PROVISION_FAILED));
        assertEquals(OrderStatus.CONFIRMED, order.getStatus());
        assertNull(order.getCancellationReason());
    }

    @Test
    @DisplayName("transitionTo rejects a bare REJECTED target; reject(reason) is the only writer")
    void transitionTo_shouldReject_whenTargetIsRejected() {
        order.transitionTo(OrderStatus.HOLD_REQUESTED);

        assertThrows(IllegalArgumentException.class, () -> order.transitionTo(OrderStatus.REJECTED));
        assertEquals(OrderStatus.HOLD_REQUESTED, order.getStatus());
        assertNull(order.getRejectionReason());
    }

    @Test
    @DisplayName("reject sets status to REJECTED_INSUFFICIENT_FUNDS when reason is INSUFFICIENT_FUNDS")
    void reject_shouldTransitionToRejectedInsufficientFunds_whenReasonIsInsufficientFunds() {
        order.transitionTo(OrderStatus.HOLD_REQUESTED);

        order.reject(OrderRejectionReason.INSUFFICIENT_FUNDS);

        assertEquals(OrderStatus.REJECTED_INSUFFICIENT_FUNDS, order.getStatus());
        assertEquals(OrderRejectionReason.INSUFFICIENT_FUNDS, order.getRejectionReason());
    }

    @Test
    @DisplayName("reject sets status to REJECTED and persists typed reason for other rejection reasons")
    void reject_shouldTransitionToRejectedAndPersistReason_whenOtherReason() {
        order.transitionTo(OrderStatus.HOLD_REQUESTED);

        order.reject(OrderRejectionReason.ACCOUNT_INACTIVE);

        assertEquals(OrderStatus.REJECTED, order.getStatus());
        assertEquals(OrderRejectionReason.ACCOUNT_INACTIVE, order.getRejectionReason());
    }

    @Test
    @DisplayName("reject rejects a null reason and leaves status and reason untouched")
    void reject_shouldThrow_whenReasonIsNull() {
        order.transitionTo(OrderStatus.HOLD_REQUESTED);

        assertThrows(IllegalArgumentException.class, () -> order.reject(null));
        assertEquals(OrderStatus.HOLD_REQUESTED, order.getStatus());
        assertNull(order.getRejectionReason());
    }

    @Test
    @DisplayName("reject from an invalid source state throws and leaves status and reason untouched")
    void reject_shouldThrow_whenSourceStateCannotReachRejected() {
        confirm(order);

        assertThrows(IllegalOrderStateTransitionException.class,
                () -> order.reject(OrderRejectionReason.ACCOUNT_INACTIVE));
        assertEquals(OrderStatus.CONFIRMED, order.getStatus());
        assertNull(order.getRejectionReason());
    }

    @Test
    @DisplayName("transitionTo REJECTED_INSUFFICIENT_FUNDS sets default INSUFFICIENT_FUNDS reason")
    void transitionTo_shouldSetDefaultRejectionReason_whenTargetIsRejectedInsufficientFunds() {
        order.transitionTo(OrderStatus.HOLD_REQUESTED);
        order.transitionTo(OrderStatus.REJECTED_INSUFFICIENT_FUNDS);

        assertEquals(OrderStatus.REJECTED_INSUFFICIENT_FUNDS, order.getStatus());
        assertEquals(OrderRejectionReason.INSUFFICIENT_FUNDS, order.getRejectionReason());
    }

    @Test
    @DisplayName("bankOrderId returns orderRef UUID string when orderRef is present")
    void bankOrderId_shouldReturnOrderRefString_whenOrderRefIsPresent() {
        UUID ref = UUID.randomUUID();
        order.setOrderRef(ref);

        assertEquals(ref.toString(), order.bankOrderId());
    }

    @Test
    @DisplayName("bankOrderId falls back to numeric id string when orderRef is null")
    void bankOrderId_shouldReturnNumericIdString_whenOrderRefIsNull() {
        order.setId(42L);
        order.setOrderRef(null);

        assertEquals("42", order.bankOrderId());
    }

    // ---- US-6268 T04: SETTLED_UNCREDITED mark ----

    private void confirm(OrderEntity target) {
        target.transitionTo(OrderStatus.HOLD_REQUESTED);
        target.transitionTo(OrderStatus.HOLD_GRANTED);
        target.transitionTo(OrderStatus.ITEM_PROVISION_REQUESTED);
        target.transitionTo(OrderStatus.ITEM_PROVISIONED);
        target.transitionTo(OrderStatus.CONFIRMED);
    }

    @Test
    @DisplayName("markSettledUncredited marks a CONFIRMED order and keeps its status (US-6268 T04)")
    void markSettledUncredited_shouldMarkConfirmedOrder() {
        confirm(order);

        order.markSettledUncredited(LifeCreditRejectionReason.ACCOUNT_INACTIVE);

        assertEquals(OrderStatus.CONFIRMED, order.getStatus());
        assertEquals(OrderSettlementMark.SETTLED_UNCREDITED, order.getSettlementMark());
        assertEquals(LifeCreditRejectionReason.ACCOUNT_INACTIVE, order.getUncreditedReason());
        assertTrue(order.isSettledUncredited());
    }

    @Test
    @DisplayName("markSettledUncredited rejects a null reason and leaves the order unmarked")
    void markSettledUncredited_shouldRejectNullReason() {
        confirm(order);

        assertThrows(IllegalArgumentException.class, () -> order.markSettledUncredited(null));
        assertNull(order.getSettlementMark());
    }

    @Test
    @DisplayName("markSettledUncredited rejects an order that is not CONFIRMED")
    void markSettledUncredited_shouldRejectNonConfirmedOrder() {
        assertThrows(IllegalStateException.class,
                () -> order.markSettledUncredited(LifeCreditRejectionReason.ACCOUNT_NOT_FOUND));
        assertNull(order.getSettlementMark());
        assertNull(order.getUncreditedReason());
    }

    @Test
    @DisplayName("markSettledUncredited rejects an order already marked")
    void markSettledUncredited_shouldRejectSecondMark() {
        confirm(order);
        order.markSettledUncredited(LifeCreditRejectionReason.ACCOUNT_INACTIVE);

        assertThrows(IllegalStateException.class,
                () -> order.markSettledUncredited(LifeCreditRejectionReason.ACCOUNT_NOT_FOUND));
        assertEquals(LifeCreditRejectionReason.ACCOUNT_INACTIVE, order.getUncreditedReason());
    }

    @Test
    @DisplayName("isSettledUncredited is false for an unmarked order")
    void isSettledUncredited_shouldBeFalseByDefault() {
        assertEquals(false, order.isSettledUncredited());
    }
}
