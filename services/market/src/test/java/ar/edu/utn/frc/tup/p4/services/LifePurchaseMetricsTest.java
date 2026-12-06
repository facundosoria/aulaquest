package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.models.enums.LifeCreditRejectionReason;
import ar.edu.utn.frc.tup.p4.services.impl.LifePurchaseMetrics;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit coverage for {@link LifePurchaseMetrics} (issue #79): both series
 * exist at {@code 0} from construction, and an increment only lands once the
 * surrounding transaction commits.
 */
class LifePurchaseMetricsTest {

    private SimpleMeterRegistry meterRegistry;

    private LifePurchaseMetrics metrics;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        metrics = new LifePurchaseMetrics(meterRegistry);
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    private Counter counter(String reason) {
        return meterRegistry.find(LifePurchaseMetrics.EVENT_SKIPPED_METRIC).tag("reason", reason).counter();
    }

    @Test
    @DisplayName("registers both skipped-event series at 0 on construction")
    void registersBothSeriesAtZero() {
        assertThat(counter(LifePurchaseMetrics.REASON_OFFER_NOT_FOUND)).isNotNull()
                .extracting(Counter::count).isEqualTo(0.0);
        assertThat(counter(LifePurchaseMetrics.REASON_INVALID_LIVES_GRANTED)).isNotNull()
                .extracting(Counter::count).isEqualTo(0.0);
    }

    @Test
    @DisplayName("increments only after the transaction commits")
    void incrementsAfterCommit() {
        TransactionSynchronizationManager.initSynchronization();

        metrics.recordOfferNotFound();
        assertThat(counter(LifePurchaseMetrics.REASON_OFFER_NOT_FOUND).count()).isEqualTo(0.0);

        TransactionSynchronizationUtils.invokeAfterCommit(TransactionSynchronizationManager.getSynchronizations());
        assertThat(counter(LifePurchaseMetrics.REASON_OFFER_NOT_FOUND).count()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("does not increment when the transaction rolls back")
    void doesNotIncrementOnRollback() {
        TransactionSynchronizationManager.initSynchronization();

        metrics.recordInvalidLivesGranted();
        TransactionSynchronizationUtils.invokeAfterCompletion(TransactionSynchronizationManager.getSynchronizations(),
                TransactionSynchronization.STATUS_ROLLED_BACK);

        assertThat(counter(LifePurchaseMetrics.REASON_INVALID_LIVES_GRANTED).count()).isEqualTo(0.0);
    }

    @Test
    @DisplayName("increments immediately when no transaction is active")
    void incrementsImmediatelyWithoutTransaction() {
        metrics.recordInvalidLivesGranted();

        assertThat(counter(LifePurchaseMetrics.REASON_INVALID_LIVES_GRANTED).count()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("registers one uncredited series per reason at 0 and increments after commit (US-6268 T04)")
    void uncreditedCounterPerReason() {
        for (LifeCreditRejectionReason reason : LifeCreditRejectionReason.values()) {
            assertThat(meterRegistry.find(LifePurchaseMetrics.UNCREDITED_METRIC).tag("reason", reason.name()).counter())
                    .isNotNull().extracting(Counter::count).isEqualTo(0.0);
        }

        metrics.recordUncredited(LifeCreditRejectionReason.ACCOUNT_INACTIVE);

        assertThat(meterRegistry.find(LifePurchaseMetrics.UNCREDITED_METRIC).tag("reason", "ACCOUNT_INACTIVE")
                .counter().count()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("registers one unmatched series per cause at 0 and increments after commit (US-6268 T04 review)")
    void unmatchedCounterPerCause() {
        for (String cause : java.util.List.of(LifePurchaseMetrics.CAUSE_ORDER_NOT_FOUND,
                LifePurchaseMetrics.CAUSE_NOT_CONFIRMED, LifePurchaseMetrics.CAUSE_NOT_LIFE)) {
            assertThat(meterRegistry.find(LifePurchaseMetrics.UNCREDITED_UNMATCHED_METRIC).tag("cause", cause).counter())
                    .isNotNull().extracting(Counter::count).isEqualTo(0.0);
        }
        TransactionSynchronizationManager.initSynchronization();

        metrics.recordUncreditedUnmatched(LifePurchaseMetrics.CAUSE_NOT_LIFE);
        assertThat(meterRegistry.find(LifePurchaseMetrics.UNCREDITED_UNMATCHED_METRIC).tag("cause", "not_life")
                .counter().count()).isEqualTo(0.0);
        org.springframework.transaction.support.TransactionSynchronizationUtils.triggerAfterCommit();

        assertThat(meterRegistry.find(LifePurchaseMetrics.UNCREDITED_UNMATCHED_METRIC).tag("cause", "not_life")
                .counter().count()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("runAfterCommit runs immediately without a transaction and after commit with one")
    void runAfterCommit() {
        java.util.concurrent.atomic.AtomicInteger runs = new java.util.concurrent.atomic.AtomicInteger();
        LifePurchaseMetrics.runAfterCommit(runs::incrementAndGet);
        assertThat(runs.get()).isEqualTo(1);

        TransactionSynchronizationManager.initSynchronization();
        LifePurchaseMetrics.runAfterCommit(runs::incrementAndGet);
        assertThat(runs.get()).isEqualTo(1);
        org.springframework.transaction.support.TransactionSynchronizationUtils.triggerAfterCommit();
        assertThat(runs.get()).isEqualTo(2);
    }
}
