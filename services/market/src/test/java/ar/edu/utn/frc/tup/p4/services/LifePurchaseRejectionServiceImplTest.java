package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.dtos.accounting.LifePurchaseRejectedPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.CreditRetryKind;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.LifeCreditRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderSettlementMark;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.impl.LifePurchaseMetrics;
import ar.edu.utn.frc.tup.p4.services.impl.LifePurchaseRejectionServiceImpl;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link LifePurchaseRejectionServiceImpl} (US-6268 T04).
 */
@ExtendWith(MockitoExtension.class)
class LifePurchaseRejectionServiceImplTest {

    private static final UUID ORDER_REF = UUID.fromString("c73e1c66-419b-4b21-b0db-6e65b7f1165d");
    private static final String STUDENT_ID = "usr-student-001";
    private static final String COURSE_ID = "COURSE_PROG4_2026";

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private LifePurchaseMetrics lifePurchaseMetrics;

    @Mock
    private CreditRetryService creditRetryService;

    private LifePurchaseRejectionServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new LifePurchaseRejectionServiceImpl(orderRepository, lifePurchaseMetrics, creditRetryService);
    }

    private static OrderEntity order(OrderStatus status) {
        LocalDateTime now = LocalDateTime.now();
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(42L)
                .orderRef(ORDER_REF)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(7L)
                .itemType(ItemType.LIFE)
                .appliedPrice(new BigDecimal("100.00"))
                .status(status)
                .idempotencyKey("idem-6268")
                .createdAt(now)
                .updatedAt(now)
                .deleted(false)
                .build();
    }

    private static LifePurchaseRejectedPayloadDto payload(String orderId, String reason) {
        return new LifePurchaseRejectedPayloadDto(orderId, STUDENT_ID, COURSE_ID, 1, reason, "detalle");
    }

    @Test
    @DisplayName("Given a CONFIRMED order found by orderRef, when ACCOUNT_INACTIVE arrives, then it is marked SETTLED_UNCREDITED")
    void marksConfirmedOrderByOrderRef() {
        OrderEntity order = order(OrderStatus.CONFIRMED);
        when(orderRepository.findByOrderRef(ORDER_REF)).thenReturn(Optional.of(order));

        service.markUncredited(payload(ORDER_REF.toString(), "ACCOUNT_INACTIVE"));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(order.getSettlementMark()).isEqualTo(OrderSettlementMark.SETTLED_UNCREDITED);
        assertThat(order.getUncreditedReason()).isEqualTo(LifeCreditRejectionReason.ACCOUNT_INACTIVE);
        verify(lifePurchaseMetrics).recordUncredited(LifeCreditRejectionReason.ACCOUNT_INACTIVE);
    }

    @Test
    @DisplayName("Given the numeric internal id Mercado sent in LIFE_PURCHASE_CONFIRMED before T03, when it arrives, then the order is marked")
    void marksOrderByNumericId() {
        OrderEntity order = order(OrderStatus.CONFIRMED);
        when(orderRepository.findByIdAndDeletedFalse(42L)).thenReturn(Optional.of(order));

        service.markUncredited(payload("42", "ACCOUNT_NOT_FOUND"));

        assertThat(order.getUncreditedReason()).isEqualTo(LifeCreditRejectionReason.ACCOUNT_NOT_FOUND);
    }

    @Test
    @DisplayName("Given an unknown reason, when the event arrives, then the order is marked with UNRECOGNIZED")
    void unknownReasonStillMarks() {
        OrderEntity order = order(OrderStatus.CONFIRMED);
        when(orderRepository.findByOrderRef(ORDER_REF)).thenReturn(Optional.of(order));

        service.markUncredited(payload(ORDER_REF.toString(), "SOMETHING_ELSE"));

        assertThat(order.getUncreditedReason()).isEqualTo(LifeCreditRejectionReason.UNRECOGNIZED);
    }

    @Test
    @DisplayName("Given the event's student/course differ from the order (data error), when it arrives, then the order is still marked")
    void mismatchStillMarks() {
        OrderEntity order = order(OrderStatus.CONFIRMED);
        when(orderRepository.findByOrderRef(ORDER_REF)).thenReturn(Optional.of(order));

        service.markUncredited(new LifePurchaseRejectedPayloadDto(ORDER_REF.toString(), "other-student", "OTHER", 1,
                "ACCOUNT_NOT_FOUND", "no account"));

        assertThat(order.isSettledUncredited()).isTrue();
    }

    @Test
    @DisplayName("Given an order that is not CONFIRMED, when the event arrives, then nothing is marked")
    void ignoresNonConfirmedOrder() {
        OrderEntity order = order(OrderStatus.ITEM_PROVISIONED);
        when(orderRepository.findByOrderRef(ORDER_REF)).thenReturn(Optional.of(order));

        service.markUncredited(payload(ORDER_REF.toString(), "ACCOUNT_INACTIVE"));

        assertThat(order.getSettlementMark()).isNull();
        verify(lifePurchaseMetrics, never()).recordUncredited(any());
        verify(lifePurchaseMetrics).recordUncreditedUnmatched(LifePurchaseMetrics.CAUSE_NOT_CONFIRMED);
    }

    @Test
    @DisplayName("Given a chest order that drew coins, when the event arrives, then nothing is marked and it is not a life")
    void ignoresCoinsChestOrder() {
        OrderEntity order = order(OrderStatus.CONFIRMED);
        order.setItemType(null);
        order.setOrderKind(OrderKind.CHEST);
        order.setChestId(5L);
        when(orderRepository.findByOrderRef(ORDER_REF)).thenReturn(Optional.of(order));

        service.markUncredited(payload(ORDER_REF.toString(), "ACCOUNT_INACTIVE"));

        assertThat(order.getSettlementMark()).isNull();
        verify(lifePurchaseMetrics, never()).recordUncredited(any());
        verify(lifePurchaseMetrics).recordUncreditedUnmatched(LifePurchaseMetrics.CAUSE_NOT_LIFE);
    }

    @Test
    @DisplayName("Given an order that is not a life purchase, when the event arrives, then nothing is marked and it is counted as unmatched")
    void ignoresNonLifeOrder() {
        OrderEntity order = order(OrderStatus.CONFIRMED);
        order.setItemType(ItemType.SHIELD);
        when(orderRepository.findByOrderRef(ORDER_REF)).thenReturn(Optional.of(order));

        service.markUncredited(payload(ORDER_REF.toString(), "ACCOUNT_INACTIVE"));

        assertThat(order.getSettlementMark()).isNull();
        verify(lifePurchaseMetrics, never()).recordUncredited(any());
        verify(lifePurchaseMetrics).recordUncreditedUnmatched(LifePurchaseMetrics.CAUSE_NOT_LIFE);
    }

    @Test
    @DisplayName("Given an order without item type snapshot (created before the column), when the event arrives, then it is marked")
    void marksOrderWithoutItemTypeSnapshot() {
        OrderEntity order = order(OrderStatus.CONFIRMED);
        order.setItemType(null);
        when(orderRepository.findByOrderRef(ORDER_REF)).thenReturn(Optional.of(order));

        service.markUncredited(payload(ORDER_REF.toString(), "ACCOUNT_INACTIVE"));

        assertThat(order.isSettledUncredited()).isTrue();
    }

    @Test
    @DisplayName("Given an order already marked, when the event arrives again, then it is a no-op")
    void alreadyMarkedIsNoOp() {
        OrderEntity order = order(OrderStatus.CONFIRMED);
        order.markSettledUncredited(LifeCreditRejectionReason.ACCOUNT_INACTIVE);
        when(orderRepository.findByOrderRef(ORDER_REF)).thenReturn(Optional.of(order));

        service.markUncredited(payload(ORDER_REF.toString(), "ACCOUNT_NOT_FOUND"));

        assertThat(order.getUncreditedReason()).isEqualTo(LifeCreditRejectionReason.ACCOUNT_INACTIVE);
        verify(lifePurchaseMetrics, never()).recordUncredited(any());
    }

    @Test
    @DisplayName("Given an unknown, blank or unparseable orderId, when the event arrives, then nothing is marked")
    void unknownOrderIsIgnored() {
        when(orderRepository.findByOrderRef(ORDER_REF)).thenReturn(Optional.empty());

        service.markUncredited(payload(ORDER_REF.toString(), "ACCOUNT_INACTIVE"));
        service.markUncredited(payload(" ", "ACCOUNT_INACTIVE"));
        service.markUncredited(payload(null, "ACCOUNT_INACTIVE"));
        service.markUncredited(payload("not-an-id", "ACCOUNT_INACTIVE"));

        verify(lifePurchaseMetrics, never()).recordUncredited(any());
        verify(lifePurchaseMetrics, org.mockito.Mockito.times(4))
                .recordUncreditedUnmatched(LifePurchaseMetrics.CAUSE_ORDER_NOT_FOUND);
    }

    @Test
    @DisplayName("Given a CONFIRMED life order, when TECHNICAL_FAILURE arrives with resends left, then it stays unmarked "
            + "and LIFE_PURCHASE_CONFIRMED is resent (tpi-market#427)")
    void technicalFailureSchedulesResend() {
        OrderEntity order = order(OrderStatus.CONFIRMED);
        when(orderRepository.findByOrderRef(ORDER_REF)).thenReturn(Optional.of(order));
        when(creditRetryService.scheduleResend(order, CreditRetryKind.LIFE)).thenReturn(true);

        service.markUncredited(payload(ORDER_REF.toString(), "TECHNICAL_FAILURE"));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(order.getSettlementMark()).isNull();
        assertThat(order.getUncreditedReason()).isNull();
        verify(lifePurchaseMetrics, never()).recordUncredited(any());
    }

    @Test
    @DisplayName("Given a CONFIRMED life order, when TECHNICAL_FAILURE arrives with no resends left, then it is marked "
            + "SETTLED_UNCREDITED with TECHNICAL_FAILURE (tpi-market#427)")
    void technicalFailureMarksOrderWhenResendsExhausted() {
        OrderEntity order = order(OrderStatus.CONFIRMED);
        when(orderRepository.findByOrderRef(ORDER_REF)).thenReturn(Optional.of(order));
        when(creditRetryService.scheduleResend(order, CreditRetryKind.LIFE)).thenReturn(false);

        service.markUncredited(payload(ORDER_REF.toString(), "TECHNICAL_FAILURE"));

        assertThat(order.getSettlementMark()).isEqualTo(OrderSettlementMark.SETTLED_UNCREDITED);
        assertThat(order.getUncreditedReason()).isEqualTo(LifeCreditRejectionReason.TECHNICAL_FAILURE);
        verify(lifePurchaseMetrics).recordUncredited(LifeCreditRejectionReason.TECHNICAL_FAILURE);
    }

    @Test
    @DisplayName("A final reason never schedules a resend")
    void finalReasonNeverResends() {
        OrderEntity order = order(OrderStatus.CONFIRMED);
        when(orderRepository.findByOrderRef(ORDER_REF)).thenReturn(Optional.of(order));

        service.markUncredited(payload(ORDER_REF.toString(), "ACCOUNT_NOT_FOUND"));

        verify(creditRetryService, never()).scheduleResend(any(), any());
        assertThat(order.getSettlementMark()).isEqualTo(OrderSettlementMark.SETTLED_UNCREDITED);
    }

    @Test
    @DisplayName("A TECHNICAL_FAILURE for an order already marked schedules nothing")
    void technicalFailureForMarkedOrderIsNoop() {
        OrderEntity order = order(OrderStatus.CONFIRMED);
        order.markSettledUncredited(LifeCreditRejectionReason.TECHNICAL_FAILURE);
        when(orderRepository.findByOrderRef(ORDER_REF)).thenReturn(Optional.of(order));

        service.markUncredited(payload(ORDER_REF.toString(), "TECHNICAL_FAILURE"));

        verify(creditRetryService, never()).scheduleResend(any(), any());
    }
}
