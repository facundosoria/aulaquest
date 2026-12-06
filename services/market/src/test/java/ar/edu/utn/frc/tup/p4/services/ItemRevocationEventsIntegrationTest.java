package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestProcessedEvents;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemRevokeFailedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemRevokedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.listeners.AccountingItemRevocationEventHandler;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderReviewReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseReviewMetrics;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration test for revocation reply events ITEM_REVOKED and ITEM_REVOKE_FAILED (US-7697 T05).
 */
@SpringBootTest
@DisplayName("US-7697 T05: Revocation reply events integration test")
class ItemRevocationEventsIntegrationTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String STUDENT_ID = "usr-student-revoke";
    private static final String PRODUCER = "tema-08-accounting-service";

    @Autowired
    private AccountingItemRevocationEventHandler revocationHandler;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private ProcessedEventRepository processedEventRepository;

    @Autowired
    private MeterRegistry meterRegistry;

    private Long offerId;

    @BeforeEach
    void setUp() {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tmpl-shield")
                .itemType(ItemType.SHIELD)
                .customName("Escudo")
                .coinPrice(100)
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

    private OrderEntity createCancelledOrder(UUID orderRef) {
        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(offerId)
                .appliedPrice(new BigDecimal("100.00"))
                .status(OrderStatus.CANCELLED)
                .orderRef(orderRef)
                .idempotencyKey("idemp-rev-" + System.nanoTime())
                .deleted(false)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
        return orderRepository.save(order);
    }

    private double revokeFailedMetricCount(String reason) {
        var counter = meterRegistry.find(PurchaseReviewMetrics.REVOKE_FAILED_METRIC)
                .tag("reason", reason).counter();
        return counter != null ? counter.count() : 0.0;
    }

    private double reviewRequiredMetricCount(OrderReviewReason reason) {
        return meterRegistry.get(PurchaseReviewMetrics.REVIEW_REQUIRED_METRIC)
                .tag("reason", reason.name()).counter().count();
    }

    @Test
    @DisplayName("ITEM_REVOKED with count=1 dedupes and preserves terminal state")
    void handleItemRevoked_shouldDedupeAndPreserveTerminalOrder() {
        UUID orderRef = UUID.randomUUID();
        OrderEntity order = createCancelledOrder(orderRef);
        UUID eventId = UUID.randomUUID();

        ItemRevokedPayloadDto payload = new ItemRevokedPayloadDto(
                UUID.randomUUID().toString(), orderRef.toString(), STUDENT_ID, COURSE_ID, 1);
        EventEnvelope<ItemRevokedPayloadDto> envelope = new EventEnvelope<>(
                eventId,
                AccountingItemRevocationEventHandler.EVENT_TYPE_ITEM_REVOKED,
                1,
                Instant.now(),
                PRODUCER,
                payload).withOrganization(TestOrganizations.ORG_A);

        revocationHandler.handleItemRevoked(envelope);

        // Dedupe recorded
        assertThat(TestProcessedEvents.contains(processedEventRepository, eventId)).isTrue();
        // Order remains CANCELLED
        OrderEntity reloaded = orderRepository.findById(order.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(reloaded.getReviewReason()).isNull();

        // Duplicate delivery is a no-op
        revocationHandler.handleItemRevoked(envelope);
        OrderEntity reloadedAfterDup = orderRepository.findById(order.getId()).orElseThrow();
        assertThat(reloadedAfterDup.getStatus()).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    @DisplayName("ITEM_REVOKED with count=0 (nothing to revoke) is idempotent and records dedupe")
    void handleItemRevoked_zeroCount_shouldDedupe() {
        UUID orderRef = UUID.randomUUID();
        OrderEntity order = createCancelledOrder(orderRef);
        UUID eventId = UUID.randomUUID();

        ItemRevokedPayloadDto payload = new ItemRevokedPayloadDto(
                UUID.randomUUID().toString(), orderRef.toString(), STUDENT_ID, COURSE_ID, 0);
        EventEnvelope<ItemRevokedPayloadDto> envelope = new EventEnvelope<>(
                eventId,
                AccountingItemRevocationEventHandler.EVENT_TYPE_ITEM_REVOKED,
                1,
                Instant.now(),
                PRODUCER,
                payload).withOrganization(TestOrganizations.ORG_A);

        revocationHandler.handleItemRevoked(envelope);

        assertThat(TestProcessedEvents.contains(processedEventRepository, eventId)).isTrue();
        OrderEntity reloaded = orderRepository.findById(order.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    @DisplayName("ITEM_REVOKE_FAILED marks order for review and emits revoke_failed metric after commit")
    void handleItemRevokeFailed_shouldMarkOrderForReview_andEmitMetric() {
        UUID orderRef = UUID.randomUUID();
        OrderEntity order = createCancelledOrder(orderRef);
        UUID eventId = UUID.randomUUID();

        double beforeRevokeFailed = revokeFailedMetricCount("USER_NOT_FOUND");
        double beforeReviewReq = reviewRequiredMetricCount(OrderReviewReason.ITEM_REVOKE_FAILED);

        ItemRevokeFailedPayloadDto payload = new ItemRevokeFailedPayloadDto(
                UUID.randomUUID().toString(), orderRef.toString(), STUDENT_ID, COURSE_ID,
                "USER_NOT_FOUND", "User not found in system");
        EventEnvelope<ItemRevokeFailedPayloadDto> envelope = new EventEnvelope<>(
                eventId,
                AccountingItemRevocationEventHandler.EVENT_TYPE_ITEM_REVOKE_FAILED,
                1,
                Instant.now(),
                PRODUCER,
                payload).withOrganization(TestOrganizations.ORG_A);

        revocationHandler.handleItemRevokeFailed(envelope);

        // Dedupe recorded
        assertThat(TestProcessedEvents.contains(processedEventRepository, eventId)).isTrue();
        // Order marked for review with ITEM_REVOKE_FAILED
        OrderEntity reloaded = orderRepository.findById(order.getId()).orElseThrow();
        assertThat(reloaded.getReviewReason()).isEqualTo(OrderReviewReason.ITEM_REVOKE_FAILED);
        // Metrics incremented
        assertThat(revokeFailedMetricCount("USER_NOT_FOUND")).isEqualTo(beforeRevokeFailed + 1);
        assertThat(reviewRequiredMetricCount(OrderReviewReason.ITEM_REVOKE_FAILED)).isEqualTo(beforeReviewReq + 1);

        // Duplicate delivery is a no-op (metrics don't increment again)
        revocationHandler.handleItemRevokeFailed(envelope);
        assertThat(revokeFailedMetricCount("USER_NOT_FOUND")).isEqualTo(beforeRevokeFailed + 1);
        assertThat(reviewRequiredMetricCount(OrderReviewReason.ITEM_REVOKE_FAILED)).isEqualTo(beforeReviewReq + 1);
    }

    @Test
    @DisplayName("ITEM_REVOKE_FAILED preserves existing review mark but still emits revoke_failed metric")
    void handleItemRevokeFailed_whenAlreadyMarked_preservesMark_andEmitsMetric() {
        UUID orderRef = UUID.randomUUID();
        OrderEntity order = createCancelledOrder(orderRef);
        order.markForReview(OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED);
        orderRepository.save(order);

        UUID eventId = UUID.randomUUID();
        double beforeRevokeFailed = revokeFailedMetricCount("ITEM_NOT_OWNED");
        double beforeItemRevokeReview = reviewRequiredMetricCount(OrderReviewReason.ITEM_REVOKE_FAILED);

        ItemRevokeFailedPayloadDto payload = new ItemRevokeFailedPayloadDto(
                UUID.randomUUID().toString(), orderRef.toString(), STUDENT_ID, COURSE_ID,
                "ITEM_NOT_OWNED", "Student does not own item");
        EventEnvelope<ItemRevokeFailedPayloadDto> envelope = new EventEnvelope<>(
                eventId,
                AccountingItemRevocationEventHandler.EVENT_TYPE_ITEM_REVOKE_FAILED,
                1,
                Instant.now(),
                PRODUCER,
                payload).withOrganization(TestOrganizations.ORG_A);

        revocationHandler.handleItemRevokeFailed(envelope);

        // Existing mark preserved
        OrderEntity reloaded = orderRepository.findById(order.getId()).orElseThrow();
        assertThat(reloaded.getReviewReason()).isEqualTo(OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED);
        // The revoke failure is still persisted in its own flag
        assertThat(reloaded.isRevokeFailed()).isTrue();
        // ITEM_REVOKE_FAILED review counter did not increment
        assertThat(reviewRequiredMetricCount(OrderReviewReason.ITEM_REVOKE_FAILED)).isEqualTo(beforeItemRevokeReview);
        // But revoke_failed counter DID increment!
        assertThat(revokeFailedMetricCount("ITEM_NOT_OWNED")).isEqualTo(beforeRevokeFailed + 1);
    }

    @Test
    @DisplayName("ITEM_REVOKED resolves order via correlationId to outbox command")
    void handleItemRevoked_resolvesByCorrelationId() {
        UUID orderRef = UUID.randomUUID();
        OrderEntity order = createCancelledOrder(orderRef);

        UUID commandEventId = UUID.randomUUID();
        OutboxEventEntity commandOutbox = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(commandEventId)
                .aggregateId(order.getId())
                .aggregateType("ORDER")
                .eventType("ITEM_REVOKE_REQUESTED")
                .payload("{}")
                .topic("accounting.events")
                .processed(true)
                .failed(false)
                .attempts(1)
                .createdAt(Instant.now())
                .build();
        outboxEventRepository.save(commandOutbox);

        UUID replyEventId = UUID.randomUUID();
        ItemRevokedPayloadDto payload = new ItemRevokedPayloadDto(
                commandEventId.toString(), orderRef.toString(), STUDENT_ID, COURSE_ID, 1);
        EventEnvelope<ItemRevokedPayloadDto> envelope = new EventEnvelope<>(
                replyEventId,
                AccountingItemRevocationEventHandler.EVENT_TYPE_ITEM_REVOKED,
                1,
                Instant.now(),
                PRODUCER,
                payload).withOrganization(TestOrganizations.ORG_A);

        revocationHandler.handleItemRevoked(envelope);

        assertThat(TestProcessedEvents.contains(processedEventRepository, replyEventId)).isTrue();
    }
}
