package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.impl.ConfirmationDeadlinePolicy;
import ar.edu.utn.frc.tup.p4.services.impl.ConfirmationDeadlineServiceImpl;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Limit;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit coverage for {@link ConfirmationDeadlineServiceImpl} (US-7697 T03):
 * every overdue order is handed to the rollback port, one order's failure
 * never aborts the page, and the keyset cursor round-robins the table. The
 * repository and the rollback port are plain mocks, so the query runs with
 * no active transaction by construction.
 */
@ExtendWith(MockitoExtension.class)
class ConfirmationDeadlineServiceImplTest {

    private static final int BATCH_SIZE = 3;
    private static final OrderCancellationReason REASON = OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED;

    /** 15:00 UTC seen from a server in ART (UTC-3), where the local time is 12:00. */
    private static final Clock ART_CLOCK = Clock.fixed(Instant.parse("2026-10-05T15:00:00Z"),
            ZoneId.of("America/Argentina/Cordoba"));

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private PurchaseRollbackService purchaseRollbackService;

    @Mock
    private OrderConfirmationService confirmationService;

    private final ConfirmationDeadlinePolicy policy = new ConfirmationDeadlinePolicy(ART_CLOCK, 90, 0.3, 300L);

    private ConfirmationDeadlineServiceImpl service;

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    @DisplayName("a batch size below 1 fails the startup")
    void constructor_shouldFailFast_whenTheBatchSizeIsBelowOne(int batchSize) {
        assertThatThrownBy(() -> new ConfirmationDeadlineServiceImpl(orderRepository, policy,
                purchaseRollbackService, confirmationService, batchSize))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("purchase.confirmation-deadline.batch-size")
                .hasMessageContaining(String.valueOf(batchSize));
    }

    @Test
    @DisplayName("a batch size of 1 is accepted")
    void constructor_shouldAcceptABatchSizeOfOne() {
        assertThatCode(() -> new ConfirmationDeadlineServiceImpl(orderRepository, policy,
                purchaseRollbackService, confirmationService, 1)).doesNotThrowAnyException();
    }

    @BeforeEach
    void setUp() {
        service = new ConfirmationDeadlineServiceImpl(orderRepository, policy, purchaseRollbackService, confirmationService,
                BATCH_SIZE);
    }

    private OrderEntity order(long id) {
        Instant now = ART_CLOCK.instant();
        ZoneId zone = ART_CLOCK.getZone();
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(id)
                .status(OrderStatus.ITEM_PROVISION_REQUESTED)
                .idempotencyKey("idemp-" + id)
                .createdAt(LocalDateTime.ofInstant(now.minusSeconds(270), zone))
                .updatedAt(LocalDateTime.ofInstant(now.minusSeconds(270), zone))
                .holdExpiresAt(LocalDateTime.ofInstant(now.plusSeconds(30), ZoneOffset.UTC))
                .build();
    }

    private List<OrderEntity> orders(long fromId, long toId) {
        return LongStream.rangeClosed(fromId, toId).mapToObj(this::order).toList();
    }

    private void mockPage(Long afterId, List<OrderEntity> page) {
        when(orderRepository.findOverdueAwaitingConfirmation(any(LocalDateTime.class),
                any(LocalDateTime.class), any(LocalDateTime.class), any(LocalDateTime.class),
                eq(afterId), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(page);
    }

    private List<Long> capturedAfterIds(int calls) {
        ArgumentCaptor<Long> afterIds = ArgumentCaptor.forClass(Long.class);
        verify(orderRepository, times(calls)).findOverdueAwaitingConfirmation(any(LocalDateTime.class),
                any(LocalDateTime.class), any(LocalDateTime.class), any(LocalDateTime.class),
                afterIds.capture(), eq(Limit.of(BATCH_SIZE)));
        return afterIds.getAllValues();
    }

    @Test
    @DisplayName("the query receives the policy's cutoffs and Limit.of(batchSize)")
    void rollBackOverdueOrders_shouldQueryWithPolicyCutoffsAndBatchLimit() {
        mockPage(0L, List.of());

        service.rollBackOverdueOrders();

        ConfirmationDeadlinePolicy.Cutoffs expected = policy.cutoffs();
        verify(orderRepository).findOverdueAwaitingConfirmation(expected.requestedHoldExpiresBefore(),
                expected.requestedUpdatedBefore(), expected.provisionedHoldExpiresBefore(),
                expected.provisionedUpdatedBefore(), 0L, Limit.of(BATCH_SIZE));
        verifyNoInteractions(purchaseRollbackService);
    }

    @Test
    @DisplayName("every overdue order is rolled back with CONFIRMATION_DEADLINE_EXCEEDED")
    void rollBackOverdueOrders_shouldRollBackEveryOrder_withDeadlineReason() {
        mockPage(0L, orders(1L, 2L));

        service.rollBackOverdueOrders();

        verify(purchaseRollbackService).rollback(1L, REASON);
        verify(purchaseRollbackService).rollback(2L, REASON);
    }

    @Test
    @DisplayName("one order's failure does not stop the remaining orders")
    void rollBackOverdueOrders_shouldContinue_whenOneRollbackFails() {
        mockPage(0L, orders(1L, 3L));
        doThrow(new ObjectOptimisticLockingFailureException(OrderEntity.class, 2L))
                .when(purchaseRollbackService).rollback(2L, REASON);

        service.rollBackOverdueOrders();

        verify(purchaseRollbackService).rollback(1L, REASON);
        verify(purchaseRollbackService).rollback(2L, REASON);
        verify(purchaseRollbackService).rollback(3L, REASON);
    }

    @Test
    @DisplayName("a full page advances the cursor to the last id")
    void rollBackOverdueOrders_shouldAdvanceCursor_onAFullPage() {
        mockPage(0L, orders(1L, BATCH_SIZE));
        mockPage((long) BATCH_SIZE, List.of());

        service.rollBackOverdueOrders();
        service.rollBackOverdueOrders();

        assertEquals(List.of(0L, (long) BATCH_SIZE), capturedAfterIds(2));
    }

    @Test
    @DisplayName("a short page resets the cursor to zero")
    void rollBackOverdueOrders_shouldResetCursor_onAShortPage() {
        when(orderRepository.findOverdueAwaitingConfirmation(any(LocalDateTime.class),
                any(LocalDateTime.class), any(LocalDateTime.class), any(LocalDateTime.class),
                anyLong(), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(orders(1L, BATCH_SIZE), orders(4L, 5L), List.of());

        service.rollBackOverdueOrders();
        service.rollBackOverdueOrders();
        service.rollBackOverdueOrders();

        assertEquals(List.of(0L, (long) BATCH_SIZE, 0L), capturedAfterIds(3));
    }

    @Test
    @DisplayName("hold with lifetime 60s at 10s after grant is not rolled back; lifetime 300s at 30s before expiry is rolled back")
    void rollBackOverdueOrders_shouldRespectPerHoldLifetimeMargin() {
        Instant now = ART_CLOCK.instant();
        ZoneId zone = ART_CLOCK.getZone();

        OrderEntity notOverdue = OrderEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .id(1L)
                .status(OrderStatus.ITEM_PROVISION_REQUESTED)
                .idempotencyKey("idemp-1")
                .createdAt(LocalDateTime.ofInstant(now.minusSeconds(10), zone))
                .holdGrantedAt(LocalDateTime.ofInstant(now.minusSeconds(10), zone))
                .updatedAt(LocalDateTime.ofInstant(now.minusSeconds(10), zone))
                .holdExpiresAt(LocalDateTime.ofInstant(now.plusSeconds(50), ZoneOffset.UTC))
                .build();

        OrderEntity overdue = OrderEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .id(2L)
                .status(OrderStatus.ITEM_PROVISION_REQUESTED)
                .idempotencyKey("idemp-2")
                .createdAt(LocalDateTime.ofInstant(now.minusSeconds(270), zone))
                .holdGrantedAt(LocalDateTime.ofInstant(now.minusSeconds(270), zone))
                .updatedAt(LocalDateTime.ofInstant(now.minusSeconds(270), zone))
                .holdExpiresAt(LocalDateTime.ofInstant(now.plusSeconds(30), ZoneOffset.UTC))
                .build();

        mockPage(0L, List.of(notOverdue, overdue));

        service.rollBackOverdueOrders();

        verify(purchaseRollbackService, org.mockito.Mockito.never()).rollback(eq(1L), any());
        verify(purchaseRollbackService).rollback(2L, REASON);
    }

    @Test
    @DisplayName("provisioned purchases reconcile before compensation")
    void rollBackOverdueOrders_shouldReconcileProvisioned_withoutDirectRollback() {
        OrderEntity credited = order(1L);
        credited.transitionTo(OrderStatus.ITEM_PROVISIONED);
        mockPage(0L, List.of(credited));

        service.rollBackOverdueOrders();

        verify(confirmationService).reconcileHoldStatus(1L);
        verifyNoInteractions(purchaseRollbackService);
    }
}
