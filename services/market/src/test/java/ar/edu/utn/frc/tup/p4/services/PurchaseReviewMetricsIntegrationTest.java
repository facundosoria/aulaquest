package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.models.enums.OrderReviewReason;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseReviewMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** Real transaction boundaries prevent false review alerts on rollback. */
@SpringBootTest
class PurchaseReviewMetricsIntegrationTest {
    @Autowired
    private PurchaseReviewMetrics metrics;
    @Autowired
    private MeterRegistry registry;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private double count() {
        return registry.get(PurchaseReviewMetrics.REVIEW_REQUIRED_METRIC)
                .tag("reason", OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED.name()).counter().count();
    }

    @Test
    void reviewMetric_shouldIncrementOnlyAfterCommit() {
        double before = count();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            metrics.recordReview(OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED);
            assertThat(count()).isEqualTo(before);
        });
        assertThat(count()).isEqualTo(before + 1);
    }

    @Test
    void reviewMetric_shouldNotIncrement_whenTransactionRollsBack() {
        double before = count();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            metrics.recordReview(OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED);
            status.setRollbackOnly();
        });
        assertThat(count()).isEqualTo(before);
    }
}
