package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderReviewReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseReviewMetrics;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseReviewService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Durable review marks preserve purchase reservations and respect caller transactions. */
@SpringBootTest
class PurchaseReviewServiceIntegrationTest {
    @Autowired
    private PurchaseReviewService reviewService;
    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private CourseCatalogOfferRepository offerRepository;
    @Autowired
    private OfferStockService stockService;
    @Autowired
    private OutboxEventRepository outboxRepository;
    @Autowired
    private MeterRegistry registry;
    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void markForReview_shouldPersistOnceAfterCommit_withoutCompensation() {
        OrderEntity original = reservedOrder();
        double before = reviewCount();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            OrderEntity managed = orderRepository.findById(original.getId()).orElseThrow();
            reviewService.markForReview(managed, OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED);
            reviewService.markForReview(managed, OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED);
            orderRepository.flush();
            assertThat(reviewCount()).isEqualTo(before);
        });

        OrderEntity committed = orderRepository.findById(original.getId()).orElseThrow();
        assertThat(committed.getReviewReason()).isEqualTo(OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED);
        assertReservationsPreserved(original, committed);
        assertThat(reviewCount()).isEqualTo(before + 1);
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> reviewService.markForReview(
                orderRepository.findById(original.getId()).orElseThrow(),
                OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED));
        assertThat(reviewCount()).isEqualTo(before + 1);
    }

    @Test
    void markForReview_shouldRollBackPersistedMark_andKeepMetricUnchanged() {
        OrderEntity original = reservedOrder();
        double before = reviewCount();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            OrderEntity managed = orderRepository.findById(original.getId()).orElseThrow();
            reviewService.markForReview(managed, OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED);
            orderRepository.flush();
            assertThat(managed.getReviewReason()).isEqualTo(OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED);
            assertThat(reviewCount()).isEqualTo(before);
            status.setRollbackOnly();
        });

        OrderEntity rolledBack = orderRepository.findById(original.getId()).orElseThrow();
        assertThat(rolledBack.getReviewReason()).isNull();
        assertReservationsPreserved(original, rolledBack);
        assertThat(reviewCount()).isEqualTo(before);
    }

    @Test
    void markRevokeFailed_shouldPersistReviewReason_andIncrementRevokeFailedCounter_afterCommit() {
        OrderEntity original = reservedOrder();
        double beforeReview = reviewCount(OrderReviewReason.ITEM_REVOKE_FAILED);
        double beforeRevokeFailed = revokeFailedCount("USER_NOT_FOUND");

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            OrderEntity managed = orderRepository.findById(original.getId()).orElseThrow();
            reviewService.markRevokeFailed(managed, "USER_NOT_FOUND");
            orderRepository.flush();
            assertThat(revokeFailedCount("USER_NOT_FOUND")).isEqualTo(beforeRevokeFailed);
        });

        OrderEntity committed = orderRepository.findById(original.getId()).orElseThrow();
        assertThat(committed.getReviewReason()).isEqualTo(OrderReviewReason.ITEM_REVOKE_FAILED);
        assertThat(reviewCount(OrderReviewReason.ITEM_REVOKE_FAILED)).isEqualTo(beforeReview + 1);
        assertThat(revokeFailedCount("USER_NOT_FOUND")).isEqualTo(beforeRevokeFailed + 1);
    }

    @Test
    void markRevokeFailed_whenOrderAlreadyMarked_preservesExistingReason_andIncrementsRevokeFailedCounter() {
        OrderEntity original = reservedOrder();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            OrderEntity managed = orderRepository.findById(original.getId()).orElseThrow();
            reviewService.markForReview(managed, OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED);
        });

        double beforeRevokeFailed = revokeFailedCount("ITEM_NOT_OWNED");
        double beforeItemRevokeReview = reviewCount(OrderReviewReason.ITEM_REVOKE_FAILED);

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            OrderEntity managed = orderRepository.findById(original.getId()).orElseThrow();
            reviewService.markRevokeFailed(managed, "ITEM_NOT_OWNED");
        });

        OrderEntity committed = orderRepository.findById(original.getId()).orElseThrow();
        // Existing review reason is preserved deliberately
        assertThat(committed.getReviewReason()).isEqualTo(OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED);
        // The revoke failure is still persisted in its own flag
        assertThat(committed.isRevokeFailed()).isTrue();
        // ITEM_REVOKE_FAILED review counter did not increment because mark was preserved
        assertThat(reviewCount(OrderReviewReason.ITEM_REVOKE_FAILED)).isEqualTo(beforeItemRevokeReview);
        // But the revoke_failed counter was still incremented after commit!
        assertThat(revokeFailedCount("ITEM_NOT_OWNED")).isEqualTo(beforeRevokeFailed + 1);
    }

    @Test
    void markRevokeFailed_onRollback_doesNotIncrementRevokeFailedCounter() {
        OrderEntity original = reservedOrder();
        double beforeRevokeFailed = revokeFailedCount("ROLLBACK_TEST");

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            OrderEntity managed = orderRepository.findById(original.getId()).orElseThrow();
            reviewService.markRevokeFailed(managed, "ROLLBACK_TEST");
            status.setRollbackOnly();
        });

        assertThat(revokeFailedCount("ROLLBACK_TEST")).isEqualTo(beforeRevokeFailed);
    }

    private double reviewCount() {
        return reviewCount(OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED);
    }

    private double reviewCount(OrderReviewReason reason) {
        return registry.get(PurchaseReviewMetrics.REVIEW_REQUIRED_METRIC)
                .tag("reason", reason.name()).counter().count();
    }

    private double revokeFailedCount(String reason) {
        var counter = registry.find(PurchaseReviewMetrics.REVOKE_FAILED_METRIC)
                .tag("reason", reason).counter();
        return counter != null ? counter.count() : 0.0;
    }

    private OrderEntity reservedOrder() {
        return new TransactionTemplate(transactionManager).execute(status -> {
            CourseCatalogOfferEntity offer = offerRepository.save(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .courseId("COURSE_PROG4_2026").templateId("review-" + UUID.randomUUID())
                    .itemType(ItemType.SHIELD).customName("Shield").coinPrice(10)
                    .totalStock(1).availableStock(1).unitsSold(0).active(true).deleted(false).build());
            String reservation = stockService.reserveIfFinite(offer).orElseThrow();
            return orderRepository.saveAndFlush(OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .courseId(offer.getCourseId()).studentId("usr-student-001").offerId(offer.getId())
                    .itemType(ItemType.SHIELD).offerName("Shield").quantity(1).appliedPrice(BigDecimal.TEN)
                    .status(OrderStatus.ITEM_PROVISIONED).orderRef(UUID.randomUUID())
                    .holdId("review-hold-" + UUID.randomUUID()).stockReservationId(reservation)
                    .holdExpiresAt(LocalDateTime.now(ZoneOffset.UTC).plusHours(1).truncatedTo(ChronoUnit.MICROS))
                    .idempotencyKey("review-" + UUID.randomUUID()).deleted(false).build());
        });
    }

    private void assertReservationsPreserved(OrderEntity original, OrderEntity persisted) {
        assertThat(persisted.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
        assertThat(persisted.getCancellationReason()).isNull();
        assertThat(persisted.getHoldId()).isEqualTo(original.getHoldId());
        assertThat(persisted.getHoldExpiresAt()).isEqualTo(original.getHoldExpiresAt());
        assertThat(persisted.getStockReservationId()).isEqualTo(original.getStockReservationId());
        assertThat(persisted.getOrderRef()).isEqualTo(original.getOrderRef());
        CourseCatalogOfferEntity offer = offerRepository.findById(original.getOfferId()).orElseThrow();
        assertThat(offer.getAvailableStock()).isZero();
        assertThat(offer.getUnitsSold()).isZero();
        assertThat(outboxRepository.findAll()).noneMatch(event -> original.getId().equals(event.getAggregateId()));
    }
}
