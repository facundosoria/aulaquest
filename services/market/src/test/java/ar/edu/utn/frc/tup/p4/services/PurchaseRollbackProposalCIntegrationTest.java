package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.BankHoldQueryClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldStatusResponseDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Proposal C failure orchestration with real stock and durable outbox rows.
 * Hold verification is mocked; these tests do not prove remote revocation.
 */
@SpringBootTest
class PurchaseRollbackProposalCIntegrationTest {

    @Autowired
    private ConfirmationDeadlineService deadlineService;
    @Autowired
    private OrderConfirmationService confirmationService;
    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private CourseCatalogOfferRepository offerRepository;
    @Autowired
    private OfferStockService stockService;
    @Autowired
    private OutboxEventRepository outboxRepository;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @MockitoBean
    private BankHoldQueryClient queryClient;

    @Test
    void missingCreditReply_shouldCompensateWithoutQuery_andIgnoreRepeatedScan() {
        OrderEntity order = waitingOrder(OrderStatus.ITEM_PROVISION_REQUESTED);
        deadlineService.rollBackOverdueOrders();
        deadlineService.rollBackOverdueOrders();
        assertCompensated(order);
        verify(queryClient, never()).getHoldStatus(eq(order.getHoldId()), any());
    }

    @Test
    void rejectedConfirmWithPendingHold_shouldWriteFullCompensationOnce() {
        OrderEntity order = waitingOrder(OrderStatus.ITEM_PROVISIONED);
        reply(order, BankHoldStatus.PENDING);
        confirmationService.reconcileHoldStatus(order.getId());
        confirmationService.reconcileHoldStatus(order.getId());
        assertCompensated(order);
    }

    @Test
    void lostConfirmedReply_shouldConfirmWithoutRevocationOrRelease() {
        OrderEntity order = waitingOrder(OrderStatus.ITEM_PROVISIONED);
        reply(order, BankHoldStatus.COMMITTED);
        deadlineService.rollBackOverdueOrders();
        OrderEntity persisted = orderRepository.findById(order.getId()).orElseThrow();
        assertEquals(OrderStatus.CONFIRMED, persisted.getStatus());
        assertEquals(0, outboxRepository.findByAggregateIdAndEventType(order.getId(),
                "ITEM_REVOKE_REQUESTED").size());
        assertEquals(0, outboxRepository.findByAggregateIdAndEventType(order.getId(),
                "HOLD_RELEASE_REQUESTED").size());
        CourseCatalogOfferEntity offer = offerRepository.findById(order.getOfferId()).orElseThrow();
        assertEquals(0, offer.getAvailableStock());
        assertEquals(1, offer.getUnitsSold());
    }

    @Test
    void unresolvedExpiredVerification_shouldPreservePurchaseAndEscalate() {
        OrderEntity order = waitingOrder(OrderStatus.ITEM_PROVISIONED);
        reply(order, BankHoldStatus.UNKNOWN);
        deadlineService.rollBackOverdueOrders();
        deadlineService.rollBackOverdueOrders();
        OrderEntity persisted = orderRepository.findById(order.getId()).orElseThrow();
        assertEquals(OrderStatus.ITEM_PROVISIONED, persisted.getStatus());
        assertNotNull(persisted.getReviewReason());
        assertEquals(0, outboxRepository.findByAggregateIdAndEventType(order.getId(),
                "ITEM_REVOKE_REQUESTED").size());
        assertEquals(0, offerRepository.findById(order.getOfferId()).orElseThrow().getAvailableStock());
        verify(queryClient).getHoldStatus(eq(order.getHoldId()), any());
    }

    private void reply(OrderEntity order, BankHoldStatus status) {
        when(queryClient.getHoldStatus(eq(order.getHoldId()), any())).thenReturn(new BankHoldStatusResponseDto(
                order.getHoldId(), order.bankOrderId(), "DIRECT_PURCHASE", BigDecimal.TEN,
                status, Instant.now().minusSeconds(1200), null));
    }

    private OrderEntity waitingOrder(OrderStatus status) {
        return new TransactionTemplate(transactionManager).execute(transaction -> {
            CourseCatalogOfferEntity offer = offerRepository.save(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .courseId("COURSE_PROG4_2026").templateId("t04-" + UUID.randomUUID())
                    .itemType(ItemType.SHIELD).customName("Shield").coinPrice(10)
                    .totalStock(1).availableStock(1).unitsSold(0).active(true).deleted(false).build());
            String reservation = stockService.reserveIfFinite(offer).orElseThrow();
            return orderRepository.saveAndFlush(OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .courseId(offer.getCourseId()).studentId("usr-student-001").offerId(offer.getId())
                    .itemType(ItemType.SHIELD).offerName("Shield").quantity(1)
                    .appliedPrice(BigDecimal.TEN).status(status)
                    .holdId("t04-hold-" + UUID.randomUUID()).stockReservationId(reservation)
                    .holdExpiresAt(LocalDateTime.ofInstant(Instant.now().minusSeconds(1200), ZoneOffset.UTC))
                    .idempotencyKey("t04-" + UUID.randomUUID()).deleted(false).build());
        });
    }

    private void assertCompensated(OrderEntity order) {
        OrderEntity persisted = orderRepository.findById(order.getId()).orElseThrow();
        assertEquals(OrderStatus.CANCELLED, persisted.getStatus());
        assertEquals(OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED,
                persisted.getCancellationReason());
        assertEquals(1, offerRepository.findById(order.getOfferId()).orElseThrow().getAvailableStock());
        assertEquals(1, outboxRepository.findByAggregateIdAndEventType(order.getId(),
                "ITEM_REVOKE_REQUESTED").size());
        assertEquals(1, outboxRepository.findByAggregateIdAndEventType(order.getId(),
                "HOLD_RELEASE_REQUESTED").size());
    }
}
