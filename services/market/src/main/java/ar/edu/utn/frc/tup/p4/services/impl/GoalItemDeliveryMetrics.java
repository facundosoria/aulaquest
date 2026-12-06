package ar.edu.utn.frc.tup.p4.services.impl;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * Counts the goal item deliveries that failed (US-9474 T04), after commit,
 * so a rolled back or lost transaction never counts.
 */
@Component
public class GoalItemDeliveryMetrics {

    /**
     * Metric name exported through the existing registry.
     */
    public static final String ITEM_DELIVERY_FAILED_METRIC = "market.goals.item_delivery_failed";

    /**
     * Tag naming why the delivery failed.
     */
    public static final String CAUSE_TAG = "cause";

    /**
     * Cause: no {@code ITEM_CREDITED} arrived within the timeout.
     */
    public static final String CAUSE_TIMEOUT = "TIMEOUT";

    /**
     * Cause: Accounting reported {@code ITEM_CREDIT_FAILED}.
     */
    public static final String CAUSE_CREDIT_FAILED = "CREDIT_FAILED";

    /**
     * Failures detected by the deadline job.
     */
    private final Counter timeoutCounter;

    /**
     * Failures reported by Accounting.
     */
    private final Counter creditFailedCounter;

    /**
     * Registers both series at zero.
     *
     * @param registry application registry
     */
    public GoalItemDeliveryMetrics(MeterRegistry registry) {
        this.timeoutCounter = Counter.builder(ITEM_DELIVERY_FAILED_METRIC).tag(CAUSE_TAG, CAUSE_TIMEOUT)
                .register(registry);
        this.creditFailedCounter = Counter.builder(ITEM_DELIVERY_FAILED_METRIC).tag(CAUSE_TAG, CAUSE_CREDIT_FAILED)
                .register(registry);
    }

    /**
     * Records a delivery the deadline job failed, once the transaction commits.
     */
    public void recordTimeout() {
        LifePurchaseMetrics.runAfterCommit(timeoutCounter::increment);
    }

    /**
     * Records a delivery Accounting failed, once the transaction commits.
     */
    public void recordCreditFailed() {
        LifePurchaseMetrics.runAfterCommit(creditFailedCounter::increment);
    }
}
