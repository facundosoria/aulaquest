package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.ItemRevokeClient;
import ar.edu.utn.frc.tup.p4.dtos.events.ItemRevokeRequestedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.services.impl.OrderClosureEffects;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseRollbackServiceImpl;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseReviewService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit coverage for {@link PurchaseRollbackServiceImpl} (US-7697 T03): a
 * real {@link TransactionTemplate} over a mocked
 * {@link PlatformTransactionManager}, as in
 * {@code OrderItemProvisionServiceImplTest}.
 */
@ExtendWith(MockitoExtension.class)
class PurchaseRollbackServiceImplTest {

    private static final Long ORDER_ID = 42L;
    private static final String STUDENT_ID = "usr-student-001";
    private static final String HOLD_ID = "hld-77";
    private static final OrderCancellationReason REASON =
            OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private BankHoldClient bankHoldClient;

    @Mock
    private ItemRevokeClient itemRevokeClient;

    @Mock
    private CourseCatalogOfferRepository offerRepository;

    @Mock
    private PurchaseReviewService reviewService;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private OrderClosureEffects orderClosureEffects;

    private PurchaseRollbackServiceImpl purchaseRollbackService;

    @BeforeEach
    void setUp() {
        lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));
        purchaseRollbackService = new PurchaseRollbackServiceImpl(orderRepository, bankHoldClient,
                new TransactionTemplate(transactionManager), orderClosureEffects, itemRevokeClient, offerRepository,
                reviewService, null);
    }

    private OrderEntity orderAt(OrderStatus status, String holdId) {
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID)
                .orderRef(UUID.fromString("11111111-2222-3333-4444-555555555555"))
                .itemType(ItemType.SHIELD)
                .courseId("COURSE_PROG4_2026")
                .studentId(STUDENT_ID)
                .offerId(7L)
                .appliedPrice(new BigDecimal("350.00"))
                .status(status)
                .holdId(holdId)
                .idempotencyKey("idemp-1234")
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .deleted(false)
                .build();
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"ITEM_PROVISION_REQUESTED", "ITEM_PROVISIONED"})
    @DisplayName("rollback: a waiting order is cancelled, its stock freed and its hold released")
    void rollback_shouldCancelFreeStockAndReleaseHold_whenOrderIsWaiting(OrderStatus status) {
        OrderEntity order = orderAt(status, HOLD_ID);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        purchaseRollbackService.rollback(ORDER_ID, REASON);

        assertEquals(OrderStatus.CANCELLED, order.getStatus());
        assertEquals(REASON, order.getCancellationReason());
        verify(orderClosureEffects).closeUnsuccessfully(order);
        verify(bankHoldClient).releaseHold(new SagaRouting(ORDER_ID, STUDENT_ID, TestOrganizations.ORG_A),
                new BankHoldReleaseRequestDto(null, HOLD_ID, BankHoldReleaseReason.PURCHASE_NOT_COMPLETED));
        verify(itemRevokeClient).requestRevoke(new SagaRouting(ORDER_ID, STUDENT_ID, TestOrganizations.ORG_A),
                new ItemRevokeRequestedPayloadDto(null, order.getOrderRef().toString(), STUDENT_ID,
                        order.getCourseId(), "PURCHASE_NOT_COMPLETED"));
    }

    @Test
    @DisplayName("rollback: an order without a hold is cancelled but no release is written")
    void rollback_shouldSkipRelease_whenHoldIdIsNull() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISION_REQUESTED, null);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        purchaseRollbackService.rollback(ORDER_ID, REASON);

        assertEquals(OrderStatus.CANCELLED, order.getStatus());
        assertEquals(REASON, order.getCancellationReason());
        verify(orderClosureEffects).closeUnsuccessfully(order);
        verify(bankHoldClient, never()).releaseHold(any(), any());
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"CONFIRMED", "CANCELLED", "HOLD_GRANTED"})
    @DisplayName("rollback: an order that already left the waiting statuses is a no-op")
    void rollback_shouldDoNothing_whenOrderLeftTheWaitingStatuses(OrderStatus status) {
        OrderEntity order = orderAt(status, HOLD_ID);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        purchaseRollbackService.rollback(ORDER_ID, REASON);

        assertEquals(status, order.getStatus());
        assertNull(order.getCancellationReason());
        verifyNoInteractions(orderClosureEffects, bankHoldClient);
    }

    @Test
    @DisplayName("rollback: a missing order is a no-op")
    void rollback_shouldDoNothing_whenOrderIsMissing() {
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.empty());

        purchaseRollbackService.rollback(ORDER_ID, REASON);

        verifyNoInteractions(orderClosureEffects, bankHoldClient);
    }

    @Test
    @DisplayName("rollback: a null reason is rejected before touching the order")
    void rollback_shouldRejectNullReason() {
        assertThrows(NullPointerException.class, () -> purchaseRollbackService.rollback(ORDER_ID, null));

        verifyNoInteractions(orderRepository, orderClosureEffects, bankHoldClient);
    }

    @Test
    void rollback_shouldNotRevokeLife() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED, HOLD_ID);
        order.setItemType(ItemType.LIFE);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        purchaseRollbackService.rollback(ORDER_ID, REASON);

        verifyNoInteractions(itemRevokeClient);
    }

    @Test
    void rollback_shouldNotRevoke_aChestOrderThatDrewCoins() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED, HOLD_ID);
        order.setItemType(null);
        order.setOfferId(null);
        order.setOrderKind(OrderKind.CHEST);
        order.setChestId(5L);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        purchaseRollbackService.rollback(ORDER_ID, REASON);

        assertEquals(OrderStatus.CANCELLED, order.getStatus());
        verifyNoInteractions(itemRevokeClient);
        verify(offerRepository, never()).findById(any());
    }

    @Test
    void rollback_shouldNotRevokeLegacyLife_withoutSnapshot() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED, HOLD_ID);
        order.setItemType(null);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(offerRepository.findById(order.getOfferId())).thenReturn(Optional.of(
                CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).itemType(ItemType.LIFE).build()));

        purchaseRollbackService.rollback(ORDER_ID, REASON);

        verifyNoInteractions(itemRevokeClient);
    }

    @Test
    void rollback_shouldCompensateOnlyOnce_whenTriggeredAgain() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISION_REQUESTED, HOLD_ID);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        purchaseRollbackService.rollback(ORDER_ID, REASON);
        purchaseRollbackService.rollback(ORDER_ID, REASON);

        verify(orderClosureEffects).closeUnsuccessfully(order);
        verify(itemRevokeClient).requestRevoke(any(), any());
        verify(bankHoldClient).releaseHold(any(), any());
    }

    @Test
    void rollbackAfterHoldRelease_shouldRevokeWithoutAnotherRelease() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED, HOLD_ID);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        purchaseRollbackService.rollbackAfterHoldRelease(ORDER_ID, REASON);

        assertEquals(OrderStatus.CANCELLED, order.getStatus());
        verify(orderClosureEffects).closeUnsuccessfully(order);
        verify(itemRevokeClient).requestRevoke(any(), any());
        verifyNoInteractions(bankHoldClient);
    }
}
