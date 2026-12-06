package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.BankHoldQueryClient;
import ar.edu.utn.frc.tup.p4.clients.ItemRevokeClient;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxBankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxItemRevokeClient;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxWriter;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.events.ItemRevokeRequestedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.listeners.AccountingHoldEventHandler;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.data.domain.Limit;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Counter;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseReviewMetrics;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmResultDto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Reloaded database evidence for atomic purchase compensation.
 */
@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
class PurchaseRollbackIntegrationTest {

    @Autowired
    private PurchaseRollbackService rollbackService;
    @Autowired
    private OrderRepository orders;
    @Autowired
    private CourseCatalogOfferRepository offers;
    @Autowired
    private OutboxEventRepository outbox;
    private OutboxItemRevokeClient revokeOutbox;
    @Autowired
    private OutboxWriter outboxWriter;
    @Autowired
    private MessagingProperties messagingProperties;
    @Autowired
    private OutboxBankHoldClient holdOutbox;
    @MockitoBean
    private ItemRevokeClient revokeClient;
    @MockitoBean
    private BankHoldClient holdClient;
    @MockitoBean
    private BankHoldQueryClient queryClient;
    @Autowired
    private AccountingHoldEventHandler holdHandler;
    @Autowired
    private OrderConfirmationService confirmationService;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private MeterRegistry registry;

    @BeforeEach
    void useRealOutboxWrites() {
        revokeOutbox = new OutboxItemRevokeClient(outboxWriter, messagingProperties);
        doAnswer(call -> {
            revokeOutbox.requestRevoke(call.getArgument(0), call.getArgument(1));
            return null;
        }).when(revokeClient).requestRevoke(any(), any());
        doAnswer(call -> {
            holdOutbox.releaseHold(call.getArgument(0), call.getArgument(1));
            return null;
        }).when(holdClient).releaseHold(any(), any());
    }

    private OrderEntity persistReservedOrder() {
        return persistReservedOrder(OrderStatus.ITEM_PROVISIONED);
    }

    private OrderEntity persistReservedOrder(OrderStatus status) {
        CourseCatalogOfferEntity offer = offers.save(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId("COURSE_ROLLBACK").templateId("shield").itemType(ItemType.SHIELD)
                .customName("Shield").coinPrice(350).totalStock(10).availableStock(9).unitsSold(0)
                .active(true).deleted(false).build());
        return orders.save(OrderEntity.builder().organizationId(TestOrganizations.ORG_A).orderRef(UUID.randomUUID()).offerId(offer.getId())
                .courseId(offer.getCourseId()).studentId("rollback-student").itemType(ItemType.SHIELD)
                .offerName("Shield").quantity(1)
                .appliedPrice(new BigDecimal("350.00")).status(status)
                .holdId("hold-" + UUID.randomUUID()).stockReservationId("reserved-" + UUID.randomUUID())
                .idempotencyKey(UUID.randomUUID().toString()).deleted(false)
                .createdAt(LocalDateTime.now()).updatedAt(LocalDateTime.now()).build());
    }

    private double missingIdentityReviews() {
        Counter counter = registry.find(PurchaseReviewMetrics.REVIEW_REQUIRED_METRIC)
                .tag("reason", "REVOKE_IDENTITY_UNRESOLVED").counter();
        return counter == null ? 0 : counter.count();
    }

    @Test
    void shouldCommitRevokeRequest_withCallerTransaction() {
        OrderEntity order = persistReservedOrder();

        new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
            revokeOutbox.requestRevoke(new SagaRouting(order.getId(), order.getStudentId(), TestOrganizations.ORG_A),
                    new ItemRevokeRequestedPayloadDto(null, order.getOrderRef().toString(), order.getStudentId(),
                            order.getCourseId(), "PURCHASE_NOT_COMPLETED"));
            outbox.flush();
            assertEquals(1, outbox.findByAggregateIdAndEventType(order.getId(), "ITEM_REVOKE_REQUESTED").size());
        });

        assertEquals(1, outbox.findByAggregateIdAndEventType(order.getId(), "ITEM_REVOKE_REQUESTED").size());
        assertEquals(OrderStatus.ITEM_PROVISIONED, orders.findById(order.getId()).orElseThrow().getStatus());
    }

    @Test
    void shouldRollBackFlushedRevokeRequest_withCallerTransaction() {
        OrderEntity order = persistReservedOrder();

        new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
            revokeOutbox.requestRevoke(new SagaRouting(order.getId(), order.getStudentId(), TestOrganizations.ORG_A),
                    new ItemRevokeRequestedPayloadDto(null, order.getOrderRef().toString(), order.getStudentId(),
                            order.getCourseId(), "PURCHASE_NOT_COMPLETED"));
            outbox.flush();
            assertEquals(1, outbox.findByAggregateIdAndEventType(order.getId(), "ITEM_REVOKE_REQUESTED").size());
            transaction.setRollbackOnly();
        });

        assertEquals(0, outbox.findByAggregateIdAndEventType(order.getId(), "ITEM_REVOKE_REQUESTED").size());
        assertEquals(OrderStatus.ITEM_PROVISIONED, orders.findById(order.getId()).orElseThrow().getStatus());
    }

    @ParameterizedTest
    @CsvSource({"ITEM_PROVISION_REQUESTED,false", "ITEM_PROVISIONED,false",
            "ITEM_PROVISION_REQUESTED,true", "ITEM_PROVISIONED,true"})
    void shouldMarkMissingIdentityForReview_withoutCompensation(OrderStatus status, boolean authoritative,
            CapturedOutput output) {
        OrderEntity persisted = persistReservedOrder(status);
        jdbc.update("UPDATE orders SET order_ref = NULL, hold_expires_at = ? WHERE id = ?",
                LocalDateTime.now().minusHours(1), persisted.getId());
        double before = missingIdentityReviews();
        for (int repeat = 0; repeat < 2; repeat++) {
            assertDoesNotThrow(() -> {
                if (authoritative) {
                    rollbackService.rollbackAfterHoldRelease(persisted.getId(),
                            OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
                } else {
                    rollbackService.rollback(persisted.getId(),
                            OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
                }
            });
        }

        OrderEntity reloaded = orders.findById(persisted.getId()).orElseThrow();
        assertEquals(status, reloaded.getStatus());
        assertNull(reloaded.getOrderRef());
        assertNull(reloaded.getCancellationReason());
        assertEquals(persisted.getStockReservationId(), reloaded.getStockReservationId());
        assertEquals(persisted.getHoldId(), reloaded.getHoldId());
        assertEquals("REVOKE_IDENTITY_UNRESOLVED", reloaded.getReviewReason().name());
        assertEquals(9, offers.findById(persisted.getOfferId()).orElseThrow().getAvailableStock());
        assertEquals(0, offers.findById(persisted.getOfferId()).orElseThrow().getUnitsSold());
        assertEquals(before + 1, missingIdentityReviews());
        String logMarker = "Purchase requires ADMIN review: orderId=" + persisted.getId() + ",";
        assertEquals(1, output.getAll().lines().filter(line -> line.contains(logMarker)).count());
        assertTrue(output.getAll().lines().anyMatch(line -> line.contains(logMarker) && line.contains("ERROR")));
        LocalDateTime future = LocalDateTime.now().plusDays(1);
        assertTrue(orders.findOverdueAwaitingConfirmation(future, future, future, future,
                persisted.getId() - 1, Limit.of(50)).stream().noneMatch(found -> found.getId().equals(persisted.getId())));
        for (String eventType : new String[]{"ITEM_REVOKE_REQUESTED", "HOLD_RELEASE_REQUESTED", "PURCHASE_FAILED"}) {
            assertEquals(0, outbox.findByAggregateIdAndEventType(persisted.getId(), eventType).size());
        }
        verifyNoInteractions(revokeClient, holdClient, queryClient);
    }

    @Test
    void shouldRollBackMissingIdentityReviewAndMetric_withCallerTransaction(CapturedOutput output) {
        OrderEntity persisted = persistReservedOrder();
        jdbc.update("UPDATE orders SET order_ref = NULL WHERE id = ?", persisted.getId());
        double before = missingIdentityReviews();

        new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
            rollbackService.rollback(persisted.getId(), OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
            assertEquals("REVOKE_IDENTITY_UNRESOLVED",
                    orders.findById(persisted.getId()).orElseThrow().getReviewReason().name());
            assertEquals(before, missingIdentityReviews());
            transaction.setRollbackOnly();
        });

        OrderEntity reloaded = orders.findById(persisted.getId()).orElseThrow();
        assertNull(reloaded.getReviewReason());
        assertNull(reloaded.getOrderRef());
        assertEquals(OrderStatus.ITEM_PROVISIONED, reloaded.getStatus());
        assertEquals(9, offers.findById(persisted.getOfferId()).orElseThrow().getAvailableStock());
        assertEquals(before, missingIdentityReviews());
        assertTrue(output.getAll().lines().noneMatch(line -> line.contains(
                "Purchase requires ADMIN review: orderId=" + persisted.getId() + ",")));
        verifyNoInteractions(revokeClient, holdClient, queryClient);
    }

    @ParameterizedTest
    @ValueSource(strings = {"revoke", "release"})
    void shouldRollBackAllEffects_whenOutboxAppendFails(String failingCommand) {
        OrderEntity order = persistReservedOrder();
        if ("revoke".equals(failingCommand)) {
            doAnswer(call -> {
                revokeOutbox.requestRevoke(call.getArgument(0), call.getArgument(1));
                throw new IllegalStateException("revoke outbox failure");
            }).when(revokeClient).requestRevoke(any(), any());
        } else {
            doAnswer(call -> {
                holdOutbox.releaseHold(call.getArgument(0), call.getArgument(1));
                throw new IllegalStateException("release outbox failure");
            }).when(holdClient).releaseHold(any(), any());
        }

        assertThrows(IllegalStateException.class, () -> rollbackService.rollback(order.getId(),
                OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED));

        assertEquals(OrderStatus.ITEM_PROVISIONED, orders.findById(order.getId()).orElseThrow().getStatus());
        assertEquals(9, offers.findById(order.getOfferId()).orElseThrow().getAvailableStock());
        for (String eventType : new String[]{"ITEM_REVOKE_REQUESTED", "HOLD_RELEASE_REQUESTED", "PURCHASE_FAILED"}) {
            assertEquals(0, outbox.findByAggregateIdAndEventType(order.getId(), eventType).size());
        }
    }

    @Test
    void shouldReleaseFiniteStockExactlyOnce() {
        OrderEntity order = persistReservedOrder();

        rollbackService.rollback(order.getId(), OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
        rollbackService.rollback(order.getId(), OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);

        assertEquals(OrderStatus.CANCELLED, orders.findById(order.getId()).orElseThrow().getStatus());
        assertEquals(10, offers.findById(order.getOfferId()).orElseThrow().getAvailableStock());
        assertEquals(0, offers.findById(order.getOfferId()).orElseThrow().getUnitsSold());
        for (String eventType : new String[]{"ITEM_REVOKE_REQUESTED", "HOLD_RELEASE_REQUESTED", "PURCHASE_FAILED"}) {
            assertEquals(1, outbox.findByAggregateIdAndEventType(order.getId(), eventType).size());
        }
    }

    @ParameterizedTest
    @CsvSource({"HOLD_RELEASED,ITEM_PROVISION_REQUESTED", "HOLD_RELEASED,ITEM_PROVISIONED",
            "HOLD_EXPIRED,ITEM_PROVISION_REQUESTED", "HOLD_EXPIRED,ITEM_PROVISIONED"})
    void shouldCompensateAuthoritativeEventOnce_withoutQueryOrRelease(String eventType, OrderStatus status) {
        OrderEntity order = persistReservedOrder(status);
        HoldEventDto payload = new HoldEventDto(null, order.getHoldId(), null, null, null, null);
        EventEnvelope<HoldEventDto> envelope = EventEnvelope.of(eventType, "accounting-service", payload)
                .withOrganization(TestOrganizations.ORG_A);

        holdHandler.handle(envelope);
        holdHandler.handle(envelope);
        holdHandler.handle(EventEnvelope.of(eventType, "accounting-service", payload)
                .withOrganization(TestOrganizations.ORG_A));

        OrderEntity reloaded = orders.findById(order.getId()).orElseThrow();
        assertEquals(OrderStatus.CANCELLED, reloaded.getStatus());
        assertEquals(OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED, reloaded.getCancellationReason());
        assertEquals(10, offers.findById(order.getOfferId()).orElseThrow().getAvailableStock());
        assertEquals(1, outbox.findByAggregateIdAndEventType(order.getId(), "ITEM_REVOKE_REQUESTED").size());
        assertEquals(1, outbox.findByAggregateIdAndEventType(order.getId(), "PURCHASE_FAILED").size());
        assertEquals(0, outbox.findByAggregateIdAndEventType(order.getId(), "HOLD_RELEASE_REQUESTED").size());
        verifyNoInteractions(holdClient, queryClient);
    }

    @Test
    void shouldRollBackCompensation_whenConfirmationWinsAfterRollbackLoadedOrder() throws Exception {
        OrderEntity order = persistReservedOrder();
        CountDownLatch loaded = new CountDownLatch(1);
        CountDownLatch confirmed = new CountDownLatch(1);
        CompletableFuture<Throwable> outcome = CompletableFuture.supplyAsync(() -> {
            try {
                new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
                    orders.findByIdAndDeletedFalse(order.getId()).orElseThrow();
                    loaded.countDown();
                    try {
                        assertTrue(confirmed.await(10, TimeUnit.SECONDS), "confirmation must commit first");
                    } catch (InterruptedException interruption) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(interruption);
                    }
                    rollbackService.rollback(order.getId(), OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
                });
                return null;
            } catch (RuntimeException failure) {
                return failure;
            }
        });
        try {
            assertTrue(loaded.await(10, TimeUnit.SECONDS), "rollback must load its stale order first");
            confirmationService.applyConfirmResult(order.getId(), new BankHoldConfirmResultDto.Confirmed(
                    new BigDecimal("350.00")));
        } finally {
            confirmed.countDown();
        }

        assertTrue(outcome.get(10, TimeUnit.SECONDS) instanceof ObjectOptimisticLockingFailureException);
        assertEquals(OrderStatus.CONFIRMED, orders.findById(order.getId()).orElseThrow().getStatus());
        assertEquals(9, offers.findById(order.getOfferId()).orElseThrow().getAvailableStock());
        assertEquals(1, offers.findById(order.getOfferId()).orElseThrow().getUnitsSold());
        for (String eventType : new String[]{"ITEM_REVOKE_REQUESTED", "HOLD_RELEASE_REQUESTED", "PURCHASE_FAILED"}) {
            assertEquals(0, outbox.findByAggregateIdAndEventType(order.getId(), eventType).size());
        }
    }
}
