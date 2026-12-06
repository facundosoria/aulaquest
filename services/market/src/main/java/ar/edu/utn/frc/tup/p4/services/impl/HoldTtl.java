package ar.edu.utn.frc.tup.p4.services.impl;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * Hold lifetime rule shared by auction bids and goal contributions: a hold
 * requested now lives until its end plus a margin, rounded up to whole
 * seconds, and never beyond the maximum Accounting accepts.
 */
final class HoldTtl {

    private HoldTtl() {
    }

    /**
     * Seconds from now to the end plus the margin, rounded up.
     * @param now moment the hold is requested
     * @param end moment the hold must outlive
     * @param margin time kept beyond the end
     * @return the hold's {@code ttl_seconds}
     */
    static long seconds(LocalDateTime now, LocalDateTime end, Duration margin) {
        Duration lifetime = Duration.between(now, end).plus(margin);
        return lifetime.getSeconds() + (lifetime.getNano() > 0 ? 1 : 0);
    }

    /**
     * Tells whether a lifetime in seconds goes beyond the maximum.
     * @param seconds required {@code ttl_seconds}
     * @param max maximum hold TTL
     * @return {@code true} when it exceeds the maximum
     */
    static boolean exceeds(long seconds, Duration max) {
        return seconds > max.toSeconds();
    }
}
