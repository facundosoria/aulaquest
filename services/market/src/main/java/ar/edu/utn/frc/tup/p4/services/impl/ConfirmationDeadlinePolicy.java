package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * Confirmation deadline of a direct purchase (US-7697 T03, Propuesta C).
 *
 * <p>The deadline is {@code holdExpiresAt - effectiveMargin}, compared in UTC,
 * the zone {@code holdExpiresAt} is stored in. The effective margin is
 * {@code min(configuredMargin, floor(lifetime * maxMarginRatio))}, where
 * {@code lifetime} is the hold's {@code holdExpiresAt} minus the timestamp
 * when the grant was observed (or falls back to the configured
 * margin when the lifetime is unknown). Legacy rows without
 * {@code holdExpiresAt} fall back to {@code updatedAt} plus the configured
 * default hold TTL, compared in the clock zone, the zone {@code updatedAt}
 * is written in.</p>
 */
@Component
public class ConfirmationDeadlinePolicy {

    /**
     * Default maximum share of a hold's real lifetime that the confirmation
     * margin may consume.
     */
    public static final double DEFAULT_MAX_MARGIN_RATIO = 0.3;

    /**
     * Application clock providing the current instant and the zone of
     * {@code updatedAt}.
     */
    private final Clock clock;

    /**
     * Configured confirmation margin in seconds before hold expiry.
     */
    private final long marginSeconds;

    /**
     * Maximum share of the hold's lifetime that the effective margin may take.
     */
    private final double maxMarginRatio;

    /**
     * Fallback direct-purchase hold TTL in seconds, used only when a legacy
     * row has no {@code holdExpiresAt}.
     */
    private final long defaultTtlSeconds;

    /**
     * Query cutoffs computed from a single clock instant.
     *
     * @param requestedHoldExpiresBefore {@code ITEM_PROVISION_REQUESTED} is
     *     overdue when {@code holdExpiresAt} is before this (UTC)
     * @param requestedUpdatedBefore legacy {@code ITEM_PROVISION_REQUESTED}
     *     is overdue when {@code updatedAt} is before this (clock zone)
     * @param provisionedHoldExpiresBefore {@code ITEM_PROVISIONED} is overdue
     *     when {@code holdExpiresAt} is before this (UTC)
     * @param provisionedUpdatedBefore legacy {@code ITEM_PROVISIONED} is
     *     overdue when {@code updatedAt} is before this (clock zone)
     */
    public record Cutoffs(LocalDateTime requestedHoldExpiresBefore, LocalDateTime requestedUpdatedBefore,
            LocalDateTime provisionedHoldExpiresBefore, LocalDateTime provisionedUpdatedBefore) {
    }

    /**
     * Builds the policy with all configurable properties.
     *
     * @param applicationClock clock providing the current instant
     * @param configuredMarginSeconds confirmation margin in seconds ({@code >= 0})
     * @param configuredMaxMarginRatio maximum share of hold lifetime used as
     *     margin, strictly in {@code (0, 1)}
     * @param configuredDefaultTtlSeconds fallback hold TTL in seconds for
     *     legacy rows without {@code holdExpiresAt} ({@code > 0})
     * @throws IllegalStateException when any parameter is out of range
     */
    public ConfirmationDeadlinePolicy(Clock applicationClock,
            @Value("${purchase.confirmation-deadline.margin-seconds:90}") long configuredMarginSeconds,
            @Value("${purchase.confirmation-deadline.max-margin-ratio:0.3}") double configuredMaxMarginRatio,
            @Value("${market.holds.direct-purchase.default-ttl-seconds:300}") long configuredDefaultTtlSeconds) {
        if (configuredMarginSeconds < 0) {
            throw new IllegalStateException("purchase.confirmation-deadline.margin-seconds must be >= 0, got "
                    + configuredMarginSeconds);
        }
        if (!Double.isFinite(configuredMaxMarginRatio)
                || configuredMaxMarginRatio <= 0.0
                || configuredMaxMarginRatio >= 1.0) {
            throw new IllegalStateException("purchase.confirmation-deadline.max-margin-ratio must be in (0, 1), got "
                    + configuredMaxMarginRatio);
        }
        if (configuredDefaultTtlSeconds <= 0) {
            throw new IllegalStateException(
                    "market.holds.direct-purchase.default-ttl-seconds must be > 0, got "
                            + configuredDefaultTtlSeconds);
        }
        this.clock = applicationClock;
        this.marginSeconds = configuredMarginSeconds;
        this.maxMarginRatio = configuredMaxMarginRatio;
        this.defaultTtlSeconds = configuredDefaultTtlSeconds;
    }

    /**
     * Tells whether the confirmation deadline of an order still waiting for
     * {@code ITEM_CREDITED} ({@code ITEM_PROVISION_REQUESTED}) has passed.
     * Any other status returns {@code false} before the time check; an
     * {@code ITEM_PROVISIONED} confirm was already sent, so it is only
     * overdue once the hold itself expired (see {@link #cutoffs()}).
     *
     * @param order order to check
     * @return {@code true} when the order is at
     *     {@code ITEM_PROVISION_REQUESTED} and its deadline is strictly in
     *     the past; {@code false} otherwise or when no timestamp is known
     */
    public boolean isPastRequestedDeadline(OrderEntity order) {
        return order.getStatus() == OrderStatus.ITEM_PROVISION_REQUESTED
                && isPastConfirmationDeadline(order);
    }

    /**
     * Tells whether the confirmation deadline of an order has passed based on
     * its timestamps, regardless of its status (Task #14242).
     *
     * @param order order to check
     * @return {@code true} when the deadline (hold expiry &lt; nowUtc +
     *     effectiveMargin, or legacy updatedAt &lt; nowLocal - (defaultTtl -
     *     legacyMargin)) is strictly in the past; {@code false} otherwise or
     *     when no timestamp is known
     */
    public boolean isPastConfirmationDeadline(OrderEntity order) {
        Instant instant = clock.instant();
        if (order.getHoldExpiresAt() != null) {
            LocalDateTime nowUtc = LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
            long effectiveMargin = effectiveMarginSeconds(order);
            return order.getHoldExpiresAt().isBefore(nowUtc.plusSeconds(effectiveMargin));
        }
        if (order.getUpdatedAt() != null) {
            LocalDateTime nowLocal = LocalDateTime.ofInstant(instant, clock.getZone());
            long legacyMargin = effectiveMarginForLifetime(defaultTtlSeconds);
            return order.getUpdatedAt().isBefore(nowLocal.minusSeconds(defaultTtlSeconds - legacyMargin));
        }
        return false;
    }

    /**
     * Computes the effective confirmation margin in seconds for the given
     * order: {@code min(configuredMargin, floor(lifetime * maxMarginRatio))},
     * where {@code lifetime} is {@code holdExpiresAt - holdGrantedAt}. When
     * either timestamp is missing or the derived lifetime is not positive,
     * falls back to the configured margin.
     *
     * @param order order whose effective confirmation margin is computed
     * @return effective margin in seconds
     */
    public long effectiveMarginSeconds(OrderEntity order) {
        if (order.getHoldExpiresAt() == null || order.getHoldGrantedAt() == null) {
            return marginSeconds;
        }
        Instant expiresAt = order.getHoldExpiresAt().toInstant(ZoneOffset.UTC);
        Instant holdGrantedAt = order.getHoldGrantedAt().atZone(clock.getZone()).toInstant();
        long lifetimeSeconds = Duration.between(holdGrantedAt, expiresAt).getSeconds();
        if (lifetimeSeconds <= 0) {
            return marginSeconds;
        }
        return effectiveMarginForLifetime(lifetimeSeconds);
    }

    /**
     * Computes {@code min(marginSeconds, floor(lifetimeSeconds * maxMarginRatio))}.
     *
     * @param lifetimeSeconds positive hold lifetime in seconds
     * @return effective margin in seconds
     */
    private long effectiveMarginForLifetime(long lifetimeSeconds) {
        long cappedByRatio = (long) Math.floor(lifetimeSeconds * maxMarginRatio);
        return Math.min(marginSeconds, cappedByRatio);
    }

    /**
     * Pins {@code holdExpiresAt} on legacy orders that were created without an
     * explicit hold expiry timestamp (US-7697 T03, Task #14242).
     *
     * <p>{@code @PreUpdate} refreshes {@code updatedAt} when the order moves to
     * {@code ITEM_PROVISIONED}; without pinning, the worker would restart the
     * legacy deadline clock long after the hold expired at Banco.</p>
     *
     * <p>If {@code holdExpiresAt} is null and {@code updatedAt} is set, pins it
     * to {@code updatedAt + defaultTtlSeconds} in UTC and, when missing, sets
     * {@code holdGrantedAt = updatedAt} (as V47's backfill did), so the margin
     * stays derived from the default TTL. Otherwise, this is a no-op.</p>
     *
     * @param order order to check and pin if legacy
     */
    public void pinLegacyHoldExpiry(OrderEntity order) {
        if (order.getHoldExpiresAt() == null && order.getUpdatedAt() != null) {
            Instant expiryInstant = order.getUpdatedAt()
                    .atZone(clock.getZone())
                    .toInstant()
                    .plusSeconds(defaultTtlSeconds);
            order.setHoldExpiresAt(LocalDateTime.ofInstant(expiryInstant, ZoneOffset.UTC));
            if (order.getHoldGrantedAt() == null) {
                order.setHoldGrantedAt(order.getUpdatedAt());
            }
        }
    }

    /**
     * Computes the overdue-query cutoffs. A confirm already sent
     * ({@code ITEM_PROVISIONED}) is only overdue once the hold itself expired.
     *
     * @return cutoffs for both waiting statuses
     */
    public Cutoffs cutoffs() {
        Instant instant = clock.instant();
        LocalDateTime nowUtc = LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
        LocalDateTime nowLocal = LocalDateTime.ofInstant(instant, clock.getZone());
        long legacyMargin = effectiveMarginForLifetime(defaultTtlSeconds);
        return new Cutoffs(nowUtc.plusSeconds(marginSeconds),
                nowLocal.minusSeconds(defaultTtlSeconds - legacyMargin),
                nowUtc,
                nowLocal.minusSeconds(defaultTtlSeconds));
    }
}
