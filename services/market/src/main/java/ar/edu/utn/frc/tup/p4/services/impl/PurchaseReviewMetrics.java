package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.enums.OrderReviewReason;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Counts durable administrative review marks after commit. */
@Component
public class PurchaseReviewMetrics {
    /** Metric name exported through the existing registry. */
    public static final String REVIEW_REQUIRED_METRIC = "market.purchase.review_required";
    /** Metric name for life credit shortfall (US-7697 T08). */
    public static final String LIFE_CREDIT_SHORTFALL_METRIC = "market.purchase.life_credit_shortfall";
    /** Distinct metric name for item revocation failures (US-7697 T05). */
    public static final String REVOKE_FAILED_METRIC = "market.purchase.revoke_failed";
    /** Tag value used when the revoke failure reason is blank or not a short code. */
    public static final String REVOKE_REASON_UNKNOWN = "UNKNOWN";
    /** Longest revoke failure reason accepted as a tag value. */
    static final int REVOKE_REASON_MAX_LENGTH = 40;
    /** Shape of an accepted revoke failure reason code. */
    private static final Pattern REVOKE_REASON_CODE = Pattern.compile("[A-Z0-9_]+");
    /** Low-cardinality type tag value when zero lives were credited. */
    public static final String SHORTFALL_TYPE_ZERO = "ZERO";
    /** Low-cardinality type tag value when partial lives were credited. */
    public static final String SHORTFALL_TYPE_PARTIAL = "PARTIAL";
    /** One bounded series for each review reason. */
    private final Map<OrderReviewReason, Counter> counters = new EnumMap<>(OrderReviewReason.class);
    /** Application meter registry for after-commit counter recording. */
    private final MeterRegistry meterRegistry;

    /**
     * Registers the review series at zero.
     *
     * @param registry application registry
     */
    public PurchaseReviewMetrics(MeterRegistry registry) {
        this.meterRegistry = registry;
        for (OrderReviewReason reason : OrderReviewReason.values()) {
            counters.put(reason, Counter.builder(REVIEW_REQUIRED_METRIC).tag("reason", reason.name())
                    .register(registry));
        }
    }

    /**
     * Records only committed marks, never rolled back writes.
     *
     * @param reason persisted review reason
     */
    public void recordReview(OrderReviewReason reason) {
        LifePurchaseMetrics.runAfterCommit(counters.get(reason)::increment);
    }

    /**
     * Records life credit shortfall after transaction commit (US-7697 T08).
     *
     * @param livesAwarded actual lives credited
     * @param purchasedLives lives purchased by the order
     */
    public void recordLifeCreditShortfall(int livesAwarded, int purchasedLives) {
        String type = livesAwarded <= 0 ? SHORTFALL_TYPE_ZERO : SHORTFALL_TYPE_PARTIAL;
        recordLifeCreditShortfall(type);
    }

    /**
     * Records life credit shortfall after transaction commit by type tag
     * (US-7697 T08).
     *
     * @param type low-cardinality type tag (ZERO or PARTIAL)
     */
    public void recordLifeCreditShortfall(String type) {
        LifePurchaseMetrics.runAfterCommit(() ->
                meterRegistry.counter(LIFE_CREDIT_SHORTFALL_METRIC, "type", type).increment());
    }

    /**
     * Records an item revoke failure after transaction commit (US-7697 T05).
     *
     * @param reason failure reason code
     */
    public void recordRevokeFailed(String reason) {
        String tagValue = normalizeRevokeFailedReason(reason);
        LifePurchaseMetrics.runAfterCommit(() ->
                meterRegistry.counter(REVOKE_FAILED_METRIC, "reason", tagValue).increment());
    }

    /**
     * Normalizes the failure reason code to preserve bounded cardinality. Only
     * short upper-case codes ({@code [A-Z0-9_]}, at most
     * {@value #REVOKE_REASON_MAX_LENGTH} characters) are used as the tag value;
     * free text coming from the payload collapses into {@code UNKNOWN}.
     *
     * @param reason raw reason string
     * @return non-blank normalized reason
     */
    static String normalizeRevokeFailedReason(String reason) {
        if (reason == null) {
            return REVOKE_REASON_UNKNOWN;
        }
        String candidate = reason.trim().toUpperCase(Locale.ROOT);
        if (candidate.length() > REVOKE_REASON_MAX_LENGTH || !REVOKE_REASON_CODE.matcher(candidate).matches()) {
            return REVOKE_REASON_UNKNOWN;
        }
        return candidate;
    }
}
