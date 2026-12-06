package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.enums.CreditRetryKind;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.Map;

/**
 * Counters of the credit command resends after a {@code TECHNICAL_FAILURE}
 * (tpi-market#427), tagged by {@code kind}. Each one is incremented after the
 * transaction commits, so a rolled back change is never counted.
 */
@Component
public class CreditRetryMetrics {

    /** Name of the counter of resends scheduled after a {@code TECHNICAL_FAILURE}. */
    public static final String SCHEDULED_METRIC = "market.credit_retry.scheduled";

    /** Name of the counter of resends written. */
    public static final String RESENT_METRIC = "market.credit_retry.resent";

    /** Name of the counter of orders whose resends ran out: alert on it. */
    public static final String EXHAUSTED_METRIC = "market.credit_retry.exhausted";

    /** Scheduled counters per kind. */
    private final Map<CreditRetryKind, Counter> scheduled = new EnumMap<>(CreditRetryKind.class);

    /** Resent counters per kind. */
    private final Map<CreditRetryKind, Counter> resent = new EnumMap<>(CreditRetryKind.class);

    /** Exhausted counters per kind. */
    private final Map<CreditRetryKind, Counter> exhausted = new EnumMap<>(CreditRetryKind.class);

    /**
     * Registers the counters.
     *
     * @param registry registry the counters are registered in
     */
    public CreditRetryMetrics(MeterRegistry registry) {
        for (CreditRetryKind kind : CreditRetryKind.values()) {
            scheduled.put(kind, Counter.builder(SCHEDULED_METRIC).tag("kind", kind.name()).register(registry));
            resent.put(kind, Counter.builder(RESENT_METRIC).tag("kind", kind.name()).register(registry));
            exhausted.put(kind, Counter.builder(EXHAUSTED_METRIC).tag("kind", kind.name()).register(registry));
        }
    }

    /**
     * Counts a scheduled resend.
     *
     * @param kind credit command kind
     */
    public void recordScheduled(CreditRetryKind kind) {
        LifePurchaseMetrics.runAfterCommit(() -> scheduled.get(kind).increment());
    }

    /**
     * Counts a written resend.
     *
     * @param kind credit command kind
     */
    public void recordResent(CreditRetryKind kind) {
        LifePurchaseMetrics.runAfterCommit(() -> resent.get(kind).increment());
    }

    /**
     * Counts an order whose resends ran out.
     *
     * @param kind credit command kind
     */
    public void recordExhausted(CreditRetryKind kind) {
        LifePurchaseMetrics.runAfterCommit(() -> exhausted.get(kind).increment());
    }
}
