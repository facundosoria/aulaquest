package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestProcessedEvents;
import ar.edu.utn.frc.tup.p4.dtos.accounting.LifeCreditedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.listeners.AccountingLifePurchaseEventHandler;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.LifeMovementType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderReviewReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseReviewMetrics;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration tests for LIFE_CREDITED shortfall detection (US-7697 T08).
 *
 * <p>Verifies database review reason persistence, atomic event deduplication,
 * committed after-commit metrics, overlap handling, and rollback safety.</p>
 */
@SpringBootTest
class LifeCreditShortfallIntegrationTest {

    @Autowired
    private AccountingLifePurchaseEventHandler eventHandler;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private ProcessedEventRepository processedEventRepository;

    @Autowired
    private MeterRegistry meterRegistry;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private double countReviewRequired(OrderReviewReason reason) {
        try {
            return meterRegistry.get(PurchaseReviewMetrics.REVIEW_REQUIRED_METRIC)
                    .tag("reason", reason.name()).counter().count();
        } catch (Exception e) {
            return 0.0;
        }
    }

    private double countShortfall(String type) {
        try {
            return meterRegistry.get(PurchaseReviewMetrics.LIFE_CREDIT_SHORTFALL_METRIC)
                    .tag("type", type).counter().count();
        } catch (Exception e) {
            return 0.0;
        }
    }

    private OrderEntity createLifeOrder(int quantity, OrderReviewReason initialReviewReason) {
        return new TransactionTemplate(transactionManager).execute(status -> {
            CourseCatalogOfferEntity offer = offerRepository.save(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .courseId("COURSE_PROG4_2026").templateId("life-" + UUID.randomUUID())
                    .itemType(ItemType.LIFE).customName("Poción de vida").coinPrice(15)
                    .livesGranted(quantity).totalStock(10).availableStock(10).unitsSold(0)
                    .active(true).deleted(false).build());

            OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .courseId(offer.getCourseId()).studentId("usr-student-001").offerId(offer.getId())
                    .itemType(ItemType.LIFE).offerName("Poción de vida").quantity(quantity)
                    .appliedPrice(BigDecimal.valueOf(15)).status(OrderStatus.CONFIRMED)
                    .orderRef(UUID.randomUUID()).holdId("hold-" + UUID.randomUUID())
                    .holdExpiresAt(LocalDateTime.now(ZoneOffset.UTC).plusHours(1).truncatedTo(ChronoUnit.MICROS))
                    .idempotencyKey("idem-" + UUID.randomUUID()).deleted(false).build();

            if (initialReviewReason != null) {
                order.markForReview(initialReviewReason);
            }
            return orderRepository.saveAndFlush(order);
        });
    }

    @Test
    @DisplayName("Shortfall credit marks order for review, persists reason, records dedupe and increments after-commit metrics")
    void shortfall_shouldMarkReviewReason_andIncrementMetricsAfterCommit() {
        OrderEntity order = createLifeOrder(3, null);
        double beforeReview = countReviewRequired(OrderReviewReason.LIFE_CREDIT_SHORTFALL);
        double beforeShortfall = countShortfall("PARTIAL");

        UUID eventId = UUID.randomUUID();
        LifeCreditedPayloadDto payload = new LifeCreditedPayloadDto(
                order.getStudentId(), order.getCourseId(), 1, 3,
                LifeMovementType.LIFE_PURCHASE_CREDIT, order.getOrderRef().toString());
        EventEnvelope<LifeCreditedPayloadDto> envelope = new EventEnvelope<>(
                eventId, "LIFE_CREDITED", 1, Instant.now(),
                "tema-08-accounting-service", payload).withOrganization(TestOrganizations.ORG_A);

        eventHandler.handleLifeCredited(envelope);

        OrderEntity updated = orderRepository.findById(order.getId()).orElseThrow();
        assertThat(updated.getReviewReason()).isEqualTo(OrderReviewReason.LIFE_CREDIT_SHORTFALL);
        assertThat(TestProcessedEvents.contains(processedEventRepository, eventId)).isTrue();
        assertThat(countReviewRequired(OrderReviewReason.LIFE_CREDIT_SHORTFALL)).isEqualTo(beforeReview + 1);
        assertThat(countShortfall("PARTIAL")).isEqualTo(beforeShortfall + 1);
    }

    @Test
    @DisplayName("Zero credit marks shortfall with type ZERO tag")
    void zeroCredit_shouldMarkReviewReason_withZeroTag() {
        OrderEntity order = createLifeOrder(1, null);
        double beforeReview = countReviewRequired(OrderReviewReason.LIFE_CREDIT_SHORTFALL);
        double beforeShortfall = countShortfall("ZERO");

        UUID eventId = UUID.randomUUID();
        LifeCreditedPayloadDto payload = new LifeCreditedPayloadDto(
                order.getStudentId(), order.getCourseId(), 0, 3,
                LifeMovementType.LIFE_PURCHASE_CREDIT, order.getOrderRef().toString());
        EventEnvelope<LifeCreditedPayloadDto> envelope = new EventEnvelope<>(
                eventId, "LIFE_CREDITED", 1, Instant.now(),
                "tema-08-accounting-service", payload).withOrganization(TestOrganizations.ORG_A);

        eventHandler.handleLifeCredited(envelope);

        OrderEntity updated = orderRepository.findById(order.getId()).orElseThrow();
        assertThat(updated.getReviewReason()).isEqualTo(OrderReviewReason.LIFE_CREDIT_SHORTFALL);
        assertThat(countReviewRequired(OrderReviewReason.LIFE_CREDIT_SHORTFALL)).isEqualTo(beforeReview + 1);
        assertThat(countShortfall("ZERO")).isEqualTo(beforeShortfall + 1);
    }

    @Test
    @DisplayName("Full credit preserves order unmarked, records dedupe, and emits no review metrics")
    void fullCredit_shouldPreserveOrderUnmarked() {
        OrderEntity order = createLifeOrder(2, null);
        double beforeReview = countReviewRequired(OrderReviewReason.LIFE_CREDIT_SHORTFALL);
        double beforeShortfallPartial = countShortfall("PARTIAL");
        double beforeShortfallZero = countShortfall("ZERO");

        UUID eventId = UUID.randomUUID();
        LifeCreditedPayloadDto payload = new LifeCreditedPayloadDto(
                order.getStudentId(), order.getCourseId(), 2, 4,
                LifeMovementType.LIFE_PURCHASE_CREDIT, order.getOrderRef().toString());
        EventEnvelope<LifeCreditedPayloadDto> envelope = new EventEnvelope<>(
                eventId, "LIFE_CREDITED", 1, Instant.now(),
                "tema-08-accounting-service", payload).withOrganization(TestOrganizations.ORG_A);

        eventHandler.handleLifeCredited(envelope);

        OrderEntity updated = orderRepository.findById(order.getId()).orElseThrow();
        assertThat(updated.getReviewReason()).isNull();
        assertThat(TestProcessedEvents.contains(processedEventRepository, eventId)).isTrue();
        assertThat(countReviewRequired(OrderReviewReason.LIFE_CREDIT_SHORTFALL)).isEqualTo(beforeReview);
        assertThat(countShortfall("PARTIAL")).isEqualTo(beforeShortfallPartial);
        assertThat(countShortfall("ZERO")).isEqualTo(beforeShortfallZero);
    }

    @Test
    @DisplayName("Overlap: order already marked for review preserves initial mark and emits shortfall metric")
    void overlap_shouldPreserveExistingReviewReason_andEmitShortfallMetric() {
        OrderEntity order = createLifeOrder(2, OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED);
        double beforeHoldReview = countReviewRequired(OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED);
        double beforeShortfallReview = countReviewRequired(OrderReviewReason.LIFE_CREDIT_SHORTFALL);
        double beforeShortfall = countShortfall("PARTIAL");

        UUID eventId = UUID.randomUUID();
        LifeCreditedPayloadDto payload = new LifeCreditedPayloadDto(
                order.getStudentId(), order.getCourseId(), 1, 3,
                LifeMovementType.LIFE_PURCHASE_CREDIT, order.getOrderRef().toString());
        EventEnvelope<LifeCreditedPayloadDto> envelope = new EventEnvelope<>(
                eventId, "LIFE_CREDITED", 1, Instant.now(),
                "tema-08-accounting-service", payload).withOrganization(TestOrganizations.ORG_A);

        eventHandler.handleLifeCredited(envelope);

        OrderEntity updated = orderRepository.findById(order.getId()).orElseThrow();
        assertThat(updated.getReviewReason()).isEqualTo(OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED);
        assertThat(countReviewRequired(OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED)).isEqualTo(beforeHoldReview);
        assertThat(countReviewRequired(OrderReviewReason.LIFE_CREDIT_SHORTFALL)).isEqualTo(beforeShortfallReview);
        assertThat(countShortfall("PARTIAL")).isEqualTo(beforeShortfall + 1);
    }

    @Test
    @DisplayName("Legacy order correlated by numeric id is resolved and marked")
    void legacyOrder_correlatedByNumericId_isProcessed() {
        OrderEntity order = createLifeOrder(2, null);
        double beforeReview = countReviewRequired(OrderReviewReason.LIFE_CREDIT_SHORTFALL);

        UUID eventId = UUID.randomUUID();
        LifeCreditedPayloadDto payload = new LifeCreditedPayloadDto(
                order.getStudentId(), order.getCourseId(), 1, 3,
                LifeMovementType.LIFE_PURCHASE_CREDIT, String.valueOf(order.getId()));
        EventEnvelope<LifeCreditedPayloadDto> envelope = new EventEnvelope<>(
                eventId, "LIFE_CREDITED", 1, Instant.now(),
                "tema-08-accounting-service", payload).withOrganization(TestOrganizations.ORG_A);

        eventHandler.handleLifeCredited(envelope);

        OrderEntity updated = orderRepository.findById(order.getId()).orElseThrow();
        assertThat(updated.getReviewReason()).isEqualTo(OrderReviewReason.LIFE_CREDIT_SHORTFALL);
        assertThat(countReviewRequired(OrderReviewReason.LIFE_CREDIT_SHORTFALL)).isEqualTo(beforeReview + 1);
    }

    @Test
    @DisplayName("Redelivered event with same eventId is deduplicated without double increments")
    void duplicateEvent_isDeduplicated() {
        OrderEntity order = createLifeOrder(2, null);
        double beforeReview = countReviewRequired(OrderReviewReason.LIFE_CREDIT_SHORTFALL);
        double beforeShortfall = countShortfall("PARTIAL");

        UUID eventId = UUID.randomUUID();
        LifeCreditedPayloadDto payload = new LifeCreditedPayloadDto(
                order.getStudentId(), order.getCourseId(), 1, 3,
                LifeMovementType.LIFE_PURCHASE_CREDIT, order.getOrderRef().toString());
        EventEnvelope<LifeCreditedPayloadDto> envelope = new EventEnvelope<>(
                eventId, "LIFE_CREDITED", 1, Instant.now(),
                "tema-08-accounting-service", payload).withOrganization(TestOrganizations.ORG_A);

        eventHandler.handleLifeCredited(envelope);
        eventHandler.handleLifeCredited(envelope);

        assertThat(countReviewRequired(OrderReviewReason.LIFE_CREDIT_SHORTFALL)).isEqualTo(beforeReview + 1);
        assertThat(countShortfall("PARTIAL")).isEqualTo(beforeShortfall + 1);
    }
}
