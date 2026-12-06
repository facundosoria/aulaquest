package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.BankHoldQueryClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldStatusResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

/**
 * Integration test (Phase 2/Phase 7, repinned US-138 T07 Phase 17, D1/KD12)
 * proving two {@code order-confirmation} spec requirements a plain Mockito
 * unit test over a mocked {@code PlatformTransactionManager} (as in
 * {@link OrderConfirmationServiceImplTest}) cannot prove: (1) a database
 * transaction IS active while the confirm outbox write
 * ({@link BankHoldClient#confirmHold}) runs, since {@code confirmOrder} is
 * now a single transaction (design "invert to 'active transaction during
 * port write'"), and no transaction is active during
 * {@link #reconcileHoldStatus}'s query, matching the unchanged
 * reconciliation-only contract (CD10); and (2) the post-rejection
 * {@code RELEASED} query outcome really persists
 * {@code CANCELLED}/{@code HOLD_NOT_SETTLED} to the database.
 */
@SpringBootTest
@DisplayName("order-confirmation: transaction boundary and RELEASED persistence")
class OrderConfirmationServiceTransactionBoundaryIntegrationTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String STUDENT_ID = "usr-student-001";
    private static final BigDecimal APPLIED_PRICE = new BigDecimal("350.00");

    @Autowired
    private OrderConfirmationService orderConfirmationService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @MockitoBean
    private BankHoldClient bankHoldClient;

    @MockitoBean
    private BankHoldQueryClient bankHoldQueryClient;

    private Long persistProvisionedOrder(String holdId) {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tmpl-1")
                .itemType(ItemType.SHIELD)
                .customName("Escudo")
                .coinPrice(350)
                .active(true)
                .deleted(false)
                .build();
        Long offerId = offerRepository.save(offer).getId();

        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(offerId)
                .appliedPrice(APPLIED_PRICE)
                .status(OrderStatus.ITEM_PROVISIONED)
                .holdId(holdId)
                .idempotencyKey("idemp-confirm-tx-boundary-" + System.nanoTime())
                .deleted(false)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
        return orderRepository.save(order).getId();
    }

    @Test
    @DisplayName("confirmOrder: a database transaction is active at the moment the confirm outbox write runs")
    void confirmOrder_shouldCallBankHoldClient_withAnActiveTransaction() {
        Long orderId = persistProvisionedOrder("hld-tx-boundary-" + System.nanoTime());

        AtomicBoolean transactionActiveDuringCall = new AtomicBoolean(false);
        doAnswer((Answer<Void>) invocation -> {
            transactionActiveDuringCall.set(TransactionSynchronizationManager.isActualTransactionActive());
            return null;
        }).when(bankHoldClient).confirmHold(any(SagaRouting.class), any(BankHoldConfirmRequestDto.class));

        orderConfirmationService.confirmOrder(orderId);

        assertTrue(transactionActiveDuringCall.get(),
                "debe haber una transaccion activa durante la escritura del comando de confirmacion en el outbox");
        OrderEntity reloaded = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
        assertEquals(OrderStatus.ITEM_PROVISIONED, reloaded.getStatus());
    }

    @Test
    @DisplayName("reconcileHoldStatus: no database transaction is active at the moment the status query runs")
    void reconcileHoldStatus_shouldQueryBanco_withNoActiveTransaction() {
        String holdId = "hld-tx-boundary-reconcile-" + System.nanoTime();
        Long orderId = persistProvisionedOrder(holdId);
        OrderEntity persisted = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();

        AtomicBoolean transactionActiveDuringCall = new AtomicBoolean(true);
        when(bankHoldQueryClient.getHoldStatus(eq(holdId), any())).thenAnswer((Answer<BankHoldStatusResponseDto>) invocation -> {
            transactionActiveDuringCall.set(TransactionSynchronizationManager.isActualTransactionActive());
            return new BankHoldStatusResponseDto(holdId, persisted.bankOrderId(), "DIRECT_PURCHASE",
                    APPLIED_PRICE, BankHoldStatus.COMMITTED, Instant.now().plusSeconds(300), null);
        });

        orderConfirmationService.reconcileHoldStatus(orderId);

        assertFalse(transactionActiveDuringCall.get(),
                "no debe haber una transaccion activa durante la consulta de reconciliacion (CD10)");
        OrderEntity reloaded = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
        assertEquals(OrderStatus.CONFIRMED, reloaded.getStatus());
    }

    @Test
    @DisplayName("reconcileHoldStatus: a RELEASED query outcome persists CANCELLED/CONFIRMATION_DEADLINE_EXCEEDED, reloaded from the DB")
    void reconcileHoldStatus_shouldPersistDeadlineRollback_whenQueryReportsReleased() {
        String holdId = "hld-tx-boundary-released-" + System.nanoTime();
        Long orderId = persistProvisionedOrder(holdId);
        OrderEntity persisted = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();

        when(bankHoldQueryClient.getHoldStatus(eq(holdId), any())).thenReturn(new BankHoldStatusResponseDto(
                holdId, persisted.bankOrderId(), "DIRECT_PURCHASE", APPLIED_PRICE, BankHoldStatus.RELEASED,
                Instant.now().plusSeconds(300), "ITEM_PROVISION_FAILED"));

        orderConfirmationService.reconcileHoldStatus(orderId);

        OrderEntity reloaded = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
        assertEquals(OrderStatus.CANCELLED, reloaded.getStatus());
        assertEquals(OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED, reloaded.getCancellationReason());
    }
}
