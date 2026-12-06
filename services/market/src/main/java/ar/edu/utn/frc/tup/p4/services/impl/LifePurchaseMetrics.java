package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.enums.LifeCreditRejectionReason;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.EnumMap;
import java.util.Map;

/**
 * Counts {@code LIFE_PURCHASE_CONFIRMED} publishes skipped after the debit
 * was committed (US-5899, issue #79). Exported to Prometheus as
 * {@code market_life_purchase_event_skipped_total}, alerted on with
 * {@code increase(market_life_purchase_event_skipped_total[5m]) > 0}.
 *
 * <p>Both series are registered at {@code 0} on construction, so the first
 * skipped event is an observable increase rather than a brand-new series,
 * and each increment is deferred until the surrounding transaction commits,
 * so a rolled-back confirmation retried by reconciliation is counted once.</p>
 *
 * <p>Also counts life purchases charged but not credited (US-6268 T04), as
 * {@code market_life_purchase_uncredited_total{reason}}: each one needs an
 * ADMIN to request the debit reversal from BackOffice, alerted on with
 * {@code increase(market_life_purchase_uncredited_total[5m]) > 0}; and the
 * rejections that matched no order, as
 * {@code market_life_purchase_uncredited_unmatched_total{cause}}.</p>
 */
@Component
public class LifePurchaseMetrics {

    /**
     * Name of the skipped-event counter.
     */
    public static final String EVENT_SKIPPED_METRIC = "market.life_purchase.event_skipped";

    /**
     * Skip reason: the purchased offer no longer exists. Counted for every
     * item type, since without the offer it is unknown whether the order was
     * a life purchase.
     */
    public static final String REASON_OFFER_NOT_FOUND = "offer_not_found";

    /**
     * Skip reason: the life offer has a null or non-positive {@code livesGranted}.
     */
    public static final String REASON_INVALID_LIVES_GRANTED = "invalid_lives_granted";

    /**
     * Name of the charged-but-not-credited counter (US-6268 T04).
     */
    public static final String UNCREDITED_METRIC = "market.life_purchase.uncredited";

    /**
     * Name of the counter of {@code LIFE_PURCHASE_REJECTED} events that could
     * not mark any order (US-6268 T04 review), tagged by {@code cause}.
     */
    public static final String UNCREDITED_UNMATCHED_METRIC = "market.life_purchase.uncredited_unmatched";

    /**
     * Unmatched cause: no order has the event's {@code orderId}.
     */
    public static final String CAUSE_ORDER_NOT_FOUND = "order_not_found";

    /**
     * Unmatched cause: the order is not {@code CONFIRMED}.
     */
    public static final String CAUSE_NOT_CONFIRMED = "not_confirmed";

    /**
     * Unmatched cause: the order is not a life purchase.
     */
    public static final String CAUSE_NOT_LIFE = "not_life";

    /**
     * Counter for {@link #REASON_OFFER_NOT_FOUND}.
     */
    private final Counter offerNotFound;

    /**
     * Counter for {@link #REASON_INVALID_LIVES_GRANTED}.
     */
    private final Counter invalidLivesGranted;

    /**
     * One {@link #UNCREDITED_METRIC} counter per Accounting rejection reason.
     */
    private final Map<LifeCreditRejectionReason, Counter> uncredited = new EnumMap<>(LifeCreditRejectionReason.class);

    /**
     * One {@link #UNCREDITED_UNMATCHED_METRIC} counter per cause.
     */
    private final Map<String, Counter> uncreditedUnmatched;

    /**
     * Registers both skipped-event series at {@code 0}.
     *
     * @param registry registry the counters are registered in
     */
    public LifePurchaseMetrics(MeterRegistry registry) {
        this.offerNotFound = register(registry, REASON_OFFER_NOT_FOUND);
        this.invalidLivesGranted = register(registry, REASON_INVALID_LIVES_GRANTED);
        for (LifeCreditRejectionReason reason : LifeCreditRejectionReason.values()) {
            uncredited.put(reason, Counter.builder(UNCREDITED_METRIC).tag("reason", reason.name()).register(registry));
        }
        uncreditedUnmatched = Map.of(
                CAUSE_ORDER_NOT_FOUND, registerUnmatched(registry, CAUSE_ORDER_NOT_FOUND),
                CAUSE_NOT_CONFIRMED, registerUnmatched(registry, CAUSE_NOT_CONFIRMED),
                CAUSE_NOT_LIFE, registerUnmatched(registry, CAUSE_NOT_LIFE));
    }

    /**
     * Records a {@code LIFE_PURCHASE_REJECTED} that could not mark any order,
     * once the surrounding transaction commits (US-6268 T04 review): coins
     * may be debited and nothing points at the order, so it must alert too.
     *
     * @param cause one of the {@code CAUSE_*} constants
     */
    public void recordUncreditedUnmatched(String cause) {
        incrementAfterCommit(uncreditedUnmatched.get(cause));
    }

    /**
     * Builds and registers one unmatched counter.
     *
     * @param registry registry the counter is registered in
     * @param cause value of the {@code cause} tag
     * @return the registered counter
     */
    private static Counter registerUnmatched(MeterRegistry registry, String cause) {
        return Counter.builder(UNCREDITED_UNMATCHED_METRIC).tag("cause", cause).register(registry);
    }

    /**
     * Records a life purchase charged but not credited by Accounting
     * (US-6268 T04), once the surrounding transaction commits.
     *
     * @param reason Accounting's rejection reason
     */
    public void recordUncredited(LifeCreditRejectionReason reason) {
        incrementAfterCommit(uncredited.get(reason));
    }

    /**
     * Records a publish skipped because the purchased offer was not found.
     */
    public void recordOfferNotFound() {
        incrementAfterCommit(offerNotFound);
    }

    /**
     * Records a publish skipped because the life offer has an invalid
     * {@code livesGranted}.
     */
    public void recordInvalidLivesGranted() {
        incrementAfterCommit(invalidLivesGranted);
    }

    /**
     * Builds and registers one skipped-event counter.
     *
     * @param registry registry the counter is registered in
     * @param reason value of the {@code reason} tag
     * @return the registered counter
     */
    private static Counter register(MeterRegistry registry, String reason) {
        return Counter.builder(EVENT_SKIPPED_METRIC).tag("reason", reason).register(registry);
    }

    /**
     * Increments the counter once the active transaction commits; never on
     * rollback. With no transaction synchronization active there is nothing
     * to roll back, so the counter is incremented immediately.
     *
     * @param counter the counter to increment
     */
    private static void incrementAfterCommit(Counter counter) {
        runAfterCommit(counter::increment);
    }

    /**
     * Runs an action once the active transaction commits; never on rollback.
     * With no transaction synchronization active, runs it immediately. Also
     * used to write audit logs only for what was actually persisted.
     *
     * @param action the action to run
     */
    public static void runAfterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }
}
