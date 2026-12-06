package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestProcessedEvents;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditFailedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.listeners.AccountingItemCreditFailedEventHandler;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration test for ITEM_CREDIT_FAILED event handling (US-7697 T05):
 * cancels with ITEM_CREDIT_FAILED, releases hold, releases stock reservation,
 * writes PURCHASE_FAILED notice, and emits ZERO ITEM_REVOKE_REQUESTED events.
 */
@SpringBootTest
@DisplayName("US-7697 T05: ITEM_CREDIT_FAILED integration test")
class ItemCreditFailedIntegrationTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String STUDENT_ID = "usr-student-credit-fail";
    private static final String ACCOUNTING_PRODUCER = "tema-08-accounting-service";

    @Autowired
    private AccountingItemCreditFailedEventHandler eventHandler;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private ProcessedEventRepository processedEventRepository;

    @Autowired
    private OfferStockService offerStockService;

    @Autowired
    private org.springframework.transaction.PlatformTransactionManager transactionManager;

    private Long offerId;

    @BeforeEach
    void setUp() {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tmpl-shield")
                .itemType(ItemType.SHIELD)
                .customName("Escudo")
                .coinPrice(250)
                .charges(3)
                .applicableChallenges(ChallengeApplicability.PRACTICAL_ONLY)
                .totalStock(1)
                .availableStock(1)
                .active(true)
                .deleted(false)
                .build();
        offerId = offerRepository.save(offer).getId();
    }

    @AfterEach
    void tearDown() {
        orderRepository.deleteAll();
        offerRepository.deleteAll();
        outboxEventRepository.deleteAll();
        processedEventRepository.deleteAll();
    }

    private OrderEntity createOrderAwaitingCredit(UUID orderRef, String holdId) {
        Optional<String> reservationId = new org.springframework.transaction.support.TransactionTemplate(
                transactionManager).execute(status -> offerStockService.reserveIfFinite(
                offerRepository.findById(offerId).orElseThrow()));
        assertThat(reservationId).isPresent();

        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(offerId)
                .itemType(ItemType.SHIELD)
                .offerName("Escudo")
                .quantity(1)
                .appliedPrice(new BigDecimal("250.00"))
                .status(OrderStatus.ITEM_PROVISION_REQUESTED)
                .holdId(holdId)
                .orderRef(orderRef)
                .stockReservationId(reservationId.get())
                .idempotencyKey("idemp-credit-fail-" + System.nanoTime())
                .deleted(false)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
        return orderRepository.save(order);
    }

    @Test
    @DisplayName("ITEM_CREDIT_FAILED cancels order, releases hold & stock, writes failure notice, with ZERO revoke")
    void handle_shouldCancelOrder_releaseHoldAndStock_writeNotice_withZeroRevoke() {
        UUID orderRef = UUID.randomUUID();
        String holdId = "hold-credit-fail-1";
        OrderEntity order = createOrderAwaitingCredit(orderRef, holdId);
        Long orderId = order.getId();

        // Verify initial availableStock is 0 due to reservation
        CourseCatalogOfferEntity reservedOffer = offerRepository.findById(offerId).orElseThrow();
        assertThat(reservedOffer.getAvailableStock()).isZero();

        UUID eventId = UUID.randomUUID();
        ItemCreditFailedPayloadDto payload = new ItemCreditFailedPayloadDto(
                STUDENT_ID,
                COURSE_ID,
                orderRef.toString(),
                "ITEM_PROVISION_SERVICE_UNAVAILABLE",
                "Service unavailable during item credit");
        EventEnvelope<ItemCreditFailedPayloadDto> envelope = new EventEnvelope<>(
                eventId,
                AccountingItemCreditFailedEventHandler.EVENT_TYPE_ITEM_CREDIT_FAILED,
                1,
                Instant.now(),
                ACCOUNTING_PRODUCER,
                payload).withOrganization(TestOrganizations.ORG_A);

        eventHandler.handle(envelope);

        // 1. Order status is CANCELLED with ITEM_CREDIT_FAILED
        OrderEntity updated = orderRepository.findById(orderId).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(updated.getCancellationReason()).isEqualTo(OrderCancellationReason.ITEM_CREDIT_FAILED);

        // 2. Available stock is restored
        CourseCatalogOfferEntity restoredOffer = offerRepository.findById(offerId).orElseThrow();
        assertThat(restoredOffer.getAvailableStock()).isEqualTo(1);

        // 3. HOLD_RELEASE_REQUESTED exists in outbox
        List<OutboxEventEntity> holdReleaseRows = outboxEventRepository
                .findByAggregateIdAndEventType(orderId, "HOLD_RELEASE_REQUESTED");
        assertThat(holdReleaseRows).hasSize(1);
        assertThat(holdReleaseRows.getFirst().getPayload()).contains("PURCHASE_NOT_COMPLETED");
        assertThat(holdReleaseRows.getFirst().getPayload()).contains(holdId);

        // 4. PURCHASE_FAILED notice exists in outbox
        List<OutboxEventEntity> noticeRows = outboxEventRepository
                .findByAggregateIdAndEventType(orderId, "PURCHASE_FAILED");
        assertThat(noticeRows).hasSize(1);
        assertThat(noticeRows.getFirst().getPayload()).contains("ITEM_DELIVERY_FAILED");

        // 5. ZERO ITEM_REVOKE_REQUESTED rows in outbox
        List<OutboxEventEntity> revokeRows = outboxEventRepository
                .findByAggregateIdAndEventType(orderId, "ITEM_REVOKE_REQUESTED");
        assertThat(revokeRows).isEmpty();

        // 6. Dedupe row in processed_events
        boolean processed = TestProcessedEvents.contains(processedEventRepository, eventId);
        assertThat(processed).isTrue();

        // 7. Duplicate delivery is idempotent no-op
        eventHandler.handle(envelope);
        List<OutboxEventEntity> holdReleaseRowsAfterDup = outboxEventRepository
                .findByAggregateIdAndEventType(orderId, "HOLD_RELEASE_REQUESTED");
        assertThat(holdReleaseRowsAfterDup).hasSize(1);
    }

    @Test
    @DisplayName("ITEM_CREDIT_FAILED resolves order by numeric fallback when orderRef is absent")
    void handle_shouldResolveOrderByNumericFallback() {
        OrderEntity order = createOrderAwaitingCredit(null, "hold-numeric-fallback");
        Long orderId = order.getId();

        UUID eventId = UUID.randomUUID();
        ItemCreditFailedPayloadDto payload = new ItemCreditFailedPayloadDto(
                STUDENT_ID,
                COURSE_ID,
                String.valueOf(orderId),
                "STUDENT_INACTIVE",
                "Student account is inactive");
        EventEnvelope<ItemCreditFailedPayloadDto> envelope = new EventEnvelope<>(
                eventId,
                AccountingItemCreditFailedEventHandler.EVENT_TYPE_ITEM_CREDIT_FAILED,
                1,
                Instant.now(),
                ACCOUNTING_PRODUCER,
                payload).withOrganization(TestOrganizations.ORG_A);

        eventHandler.handle(envelope);

        OrderEntity updated = orderRepository.findById(orderId).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(updated.getCancellationReason()).isEqualTo(OrderCancellationReason.ITEM_CREDIT_FAILED);
    }

    @Test
    @DisplayName("ITEM_CREDIT_FAILED on terminal CONFIRMED order does not revert status")
    void handle_shouldNotRevertTerminalOrder() {
        UUID orderRef = UUID.randomUUID();
        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(offerId)
                .appliedPrice(new BigDecimal("250.00"))
                .status(OrderStatus.CONFIRMED)
                .holdId("hold-terminal")
                .orderRef(orderRef)
                .idempotencyKey("idemp-terminal-" + System.nanoTime())
                .deleted(false)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
        OrderEntity saved = orderRepository.save(order);

        UUID eventId = UUID.randomUUID();
        ItemCreditFailedPayloadDto payload = new ItemCreditFailedPayloadDto(
                STUDENT_ID,
                COURSE_ID,
                orderRef.toString(),
                "LATE_FAILURE",
                "Late credit failure");
        EventEnvelope<ItemCreditFailedPayloadDto> envelope = new EventEnvelope<>(
                eventId,
                AccountingItemCreditFailedEventHandler.EVENT_TYPE_ITEM_CREDIT_FAILED,
                1,
                Instant.now(),
                ACCOUNTING_PRODUCER,
                payload).withOrganization(TestOrganizations.ORG_A);

        eventHandler.handle(envelope);

        OrderEntity reloaded = orderRepository.findById(saved.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
    }
}
