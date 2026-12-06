package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import lombok.Data;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Configuration of the asynchronous provisioning of challenge template
 * repositories, bound from the {@code app.challenges.provisioning} prefix. The
 * provisioning is always asynchronous; the properties only tune it.
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.challenges.provisioning")
@SuppressWarnings("PMD.CommentSize")
public class ChallengeProvisioningProperties {

    /** Default number of attempts, including the first one, before a retryable failure gives up. */
    private static final int DEFAULT_MAX_ATTEMPTS = 5;

    /** Default wait before the second attempt; it doubles with every further attempt. */
    private static final Duration DEFAULT_INITIAL_BACKOFF = Duration.ofSeconds(2);

    /** Default upper bound of the wait between two attempts. */
    private static final Duration DEFAULT_MAX_BACKOFF = Duration.ofSeconds(60);

    /** Default lease a running attempt takes on a row; it must outlast one whole provisioning. */
    private static final Duration DEFAULT_LEASE = Duration.ofMinutes(2);

    /** Default pause between two sweeps. */
    private static final Duration DEFAULT_SWEEPER_INTERVAL = Duration.ofSeconds(15);

    /** Default number of rows one sweep hands to the executor. */
    private static final int DEFAULT_SWEEPER_BATCH_SIZE = 5;

    /** Default core threads of the provisioning executor. */
    private static final int DEFAULT_CORE_THREADS = 2;

    /** Default maximum threads of the provisioning executor. */
    private static final int DEFAULT_MAX_THREADS = 4;

    /** Default queue of the provisioning executor. */
    private static final int DEFAULT_QUEUE_CAPACITY = 50;

    /** Default threads of the sweeper scheduler, which is never the default single-thread one. */
    private static final int DEFAULT_SWEEPER_THREADS = 2;

    /** Default retries a professor may request for one challenge inside a window. */
    private static final int DEFAULT_RETRIES_PER_WINDOW = 3;

    /** Default window of the manual retry rate limit. */
    private static final Duration DEFAULT_RETRY_WINDOW = Duration.ofMinutes(1);

    /** Default seconds a caller is told to wait while the repository is being created. */
    private static final int DEFAULT_RETRY_AFTER_SECONDS = 3;

    /**
     * Attempts a row may take, including the first one, before a failure that
     * could be retried is declared permanent.
     */
    private int maxAttempts = DEFAULT_MAX_ATTEMPTS;

    /**
     * Wait before the second attempt of a retryable failure; it doubles with
     * every further attempt and is capped by {@link #maxBackoff}.
     */
    private Duration initialBackoff = DEFAULT_INITIAL_BACKOFF;

    /**
     * Upper bound of the wait between two attempts.
     */
    private Duration maxBackoff = DEFAULT_MAX_BACKOFF;

    /**
     * Lease a running attempt takes on a row. It must outlast one whole
     * provisioning, so an interrupted attempt is only recovered afterwards.
     */
    private Duration lease = DEFAULT_LEASE;

    /**
     * Pause between two sweeps of the rows nobody holds a lease on.
     */
    private Duration sweeperInterval = DEFAULT_SWEEPER_INTERVAL;

    /**
     * Rows one sweep hands to the executor.
     */
    private int sweeperBatchSize = DEFAULT_SWEEPER_BATCH_SIZE;

    /**
     * Core threads of the provisioning executor.
     */
    private int coreThreads = DEFAULT_CORE_THREADS;

    /**
     * Maximum threads of the provisioning executor.
     */
    private int maxThreads = DEFAULT_MAX_THREADS;

    /**
     * Queue of the provisioning executor. A full queue costs the sweeper
     * interval, never the provisioning: the row stays durable.
     */
    private int queueCapacity = DEFAULT_QUEUE_CAPACITY;

    /**
     * Threads of the sweeper scheduler.
     */
    private int sweeperThreads = DEFAULT_SWEEPER_THREADS;

    /**
     * Retries a professor may request for one challenge inside {@link #retryWindow}.
     */
    private int retriesPerWindow = DEFAULT_RETRIES_PER_WINDOW;

    /**
     * Window of the manual retry rate limit.
     */
    private Duration retryWindow = DEFAULT_RETRY_WINDOW;

    /**
     * Seconds a reader is told to wait ({@code Retry-After}) when an operation
     * needs the repository while it is still being created.
     */
    private int retryAfterSeconds = DEFAULT_RETRY_AFTER_SECONDS;
}
