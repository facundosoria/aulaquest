package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/** Bounds unresolved verification using the same expiry fallback as T03. */
@Component
public class PurchaseReviewPolicy {
    /** Application clock, including the zone of legacy audit timestamps. */
    private final Clock clock;
    /** Allowed verification delay after hold expiry, in seconds. */
    private final long delaySeconds;
    /**
     * Fallback direct-purchase hold TTL in seconds for legacy rows without
     * {@code holdExpiresAt}.
     */
    private final long defaultTtlSeconds;

    /**
     * Builds the bounded retry policy.
     *
     * @param applicationClock application clock
     * @param configuredDelaySeconds allowed delay after expiry ({@code >= 0})
     * @param configuredDefaultTtlSeconds fallback hold TTL in seconds for
     *     legacy rows without {@code holdExpiresAt} ({@code > 0})
     */
    public PurchaseReviewPolicy(Clock applicationClock,
            @Value("${purchase.confirmation-deadline.review-delay-seconds:600}") long configuredDelaySeconds,
            @Value("${market.holds.direct-purchase.default-ttl-seconds:300}") long configuredDefaultTtlSeconds) {
        if (configuredDelaySeconds < 0) {
            throw new IllegalStateException("purchase.confirmation-deadline.review-delay-seconds must be >= 0");
        }
        if (configuredDefaultTtlSeconds <= 0) {
            throw new IllegalStateException(
                    "market.holds.direct-purchase.default-ttl-seconds must be > 0, got "
                            + configuredDefaultTtlSeconds);
        }
        clock = applicationClock;
        delaySeconds = configuredDelaySeconds;
        defaultTtlSeconds = configuredDefaultTtlSeconds;
    }

    /**
     * Checks the retry cutoff; missing all expiry evidence escalates safely.
     *
     * @param order order being verified
     * @return true when verification may no longer be retried
     */
    public boolean isPastCutoff(OrderEntity order) {
        Instant expiry;
        if (order.getHoldExpiresAt() != null) {
            expiry = order.getHoldExpiresAt().toInstant(ZoneOffset.UTC);
        } else {
            LocalDateTime updated = order.getUpdatedAt();
            if (updated == null) {
                return true;
            }
            expiry = updated.atZone(clock.getZone()).toInstant().plusSeconds(defaultTtlSeconds);
        }
        return clock.instant().isAfter(expiry.plusSeconds(delaySeconds));
    }
}
