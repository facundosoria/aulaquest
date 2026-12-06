package ar.edu.utn.frc.tup.p4.attempts.integration;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Tuning for opening practical attempts before their Tema 05 workspace is READY.
 *
 * @param enabled whether practical attempts open asynchronously
 * @param intervalMs delay between provisioning sweeps in milliseconds
 * @param initialDelayMs delay before the first provisioning sweep in milliseconds
 * @param timeout how long an attempt may stay in PROVISIONING before it is treated as FAILED
 * @param batchSize provisioning attempts processed per sweep
 */
@SuppressWarnings("PMD.CommentSize")
@ConfigurationProperties(prefix = "app.attempts.async-provisioning")
public record AsyncProvisioningProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("2500") long intervalMs,
        @DefaultValue("2500") long initialDelayMs,
        @DefaultValue("PT2M") Duration timeout,
        @DefaultValue("5") int batchSize) {

    /** Default delay between provisioning sweeps in milliseconds. */
    public static final long DEFAULT_INTERVAL_MS = 2500L;

    /** Default delay before the first provisioning sweep in milliseconds. */
    public static final long DEFAULT_INITIAL_DELAY_MS = 2500L;

    /** Default time an attempt may stay in PROVISIONING before it is treated as FAILED. */
    public static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(2);

    /** Default provisioning attempts processed per sweep. */
    public static final int DEFAULT_BATCH_SIZE = 5;

    /** Minimum delay between provisioning sweeps in milliseconds. */
    private static final long MIN_INTERVAL_MS = 1L;

    /** Minimum provisioning attempts processed per sweep. */
    private static final int MIN_BATCH_SIZE = 1;

    /**
     * Validates the configured bounds when the properties are bound.
     *
     * @param enabled whether practical attempts open asynchronously
     * @param intervalMs delay between provisioning sweeps in milliseconds
     * @param initialDelayMs delay before the first provisioning sweep in milliseconds
     * @param timeout how long an attempt may stay in PROVISIONING before it is treated as FAILED
     * @param batchSize provisioning attempts processed per sweep
     */
    public AsyncProvisioningProperties {
        if (intervalMs < MIN_INTERVAL_MS) {
            throw new IllegalArgumentException(
                    "app.attempts.async-provisioning.interval-ms must be at least 1 millisecond");
        }
        if (initialDelayMs < 0) {
            throw new IllegalArgumentException(
                    "app.attempts.async-provisioning.initial-delay-ms must not be negative");
        }
        if (timeout == null || !timeout.isPositive()) {
            throw new IllegalArgumentException(
                    "app.attempts.async-provisioning.timeout must be a positive duration");
        }
        if (batchSize < MIN_BATCH_SIZE) {
            throw new IllegalArgumentException(
                    "app.attempts.async-provisioning.batch-size must be at least 1");
        }
    }
}
