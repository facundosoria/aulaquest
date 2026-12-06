package ar.edu.utn.frc.tup.p4.services.impl;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Immutable settings record for {@link HoldRequestTimeoutServiceImpl}, bound
 * from the {@code purchase.hold-request-timeout.*} properties.
 *
 * @param batchSize maximum number of orders evaluated per tick
 * @param timeoutSeconds seconds in {@code HOLD_REQUESTED} before timeout
 * @param maxUnknownSeconds maximum seconds in {@code HOLD_REQUESTED}
 *     when Accounting is unreachable before forcing expiration
 * @param queryAccounting whether a timed-out order asks Accounting for its
 *     hold before expiring; {@code false} expires it directly, as before the
 *     hold-by-order endpoint existed (tpi-accounting#499)
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public record HoldRequestTimeoutSettings(
        @Value("${purchase.hold-request-timeout.batch-size:50}") int batchSize,
        @Value("${purchase.hold-request-timeout.timeout-seconds:300}") int timeoutSeconds,
        @Value("${purchase.hold-request-timeout.max-unknown-seconds:900}") int maxUnknownSeconds,
        @Value("${purchase.hold-request-timeout.query-accounting:false}") boolean queryAccounting) {

    /**
     * Smallest valid batch size.
     */
    public static final int MIN_BATCH_SIZE = 1;

    /**
     * Smallest valid timeout in seconds.
     */
    public static final int MIN_TIMEOUT_SECONDS = 1;

    /**
     * Compact constructor validating invariants and autowired by Spring.
     *
     * @throws IllegalStateException when any constraint is violated
     */
    @Autowired
    public HoldRequestTimeoutSettings {
        if (batchSize < MIN_BATCH_SIZE) {
            throw new IllegalStateException("purchase.hold-request-timeout.batch-size must be at least 1, got "
                    + batchSize);
        }
        if (timeoutSeconds < MIN_TIMEOUT_SECONDS) {
            throw new IllegalStateException("purchase.hold-request-timeout.timeout-seconds must be at least 1, got "
                    + timeoutSeconds);
        }
        if (maxUnknownSeconds <= timeoutSeconds) {
            throw new IllegalStateException("purchase.hold-request-timeout.max-unknown-seconds must be greater than "
                    + "timeout-seconds (" + timeoutSeconds + "), got " + maxUnknownSeconds);
        }
    }
}
