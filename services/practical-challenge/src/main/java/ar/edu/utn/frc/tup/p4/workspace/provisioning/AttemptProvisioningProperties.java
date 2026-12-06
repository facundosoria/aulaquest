package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import lombok.Data;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Configuration of the asynchronous provisioning of attempt workspaces, bound
 * from the {@code app.attempts.provisioning} prefix. The provisioning is always
 * asynchronous; the properties only tune it. By default {@code POST /attempts}
 * still waits up to {@link #syncWait} for the outcome, so a caller that has not
 * opted into the asynchronous answer ({@code Prefer: respond-async}) observes
 * what it always did.
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.attempts.provisioning")
@SuppressWarnings("PMD.CommentSize")
public class AttemptProvisioningProperties implements InitializingBean {

    /** Default number of attempts, including the first one, before a retryable failure gives up. */
    private static final int DEFAULT_MAX_ATTEMPTS = 5;

    /** Default wait before the second attempt; it doubles with every further attempt. */
    private static final Duration DEFAULT_INITIAL_BACKOFF = Duration.ofSeconds(2);

    /** Default upper bound of the wait between two attempts. */
    private static final Duration DEFAULT_MAX_BACKOFF = Duration.ofSeconds(60);

    /** Default lease a running attempt takes on a row; it is renewed at every step. */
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

    /** Default time {@code POST /attempts} waits for the workspace of a caller that did not ask for the async answer. */
    private static final Duration DEFAULT_SYNC_WAIT = Duration.ofSeconds(12);

    /** Default pause between two reads of the row while {@code POST /attempts} waits. */
    private static final Duration DEFAULT_SYNC_POLL_INTERVAL = Duration.ofMillis(250);

    /** Read timeout of the known synchronous caller (Motor); the wait must stay below it. */
    private static final Duration CALLER_READ_TIMEOUT = Duration.ofSeconds(20);

    /** Default seconds a caller is told to wait ({@code Retry-After}) when the workspace is still being prepared. */
    private static final int DEFAULT_RETRY_AFTER_SECONDS = 3;

    /** Default technical limit of the repository preparation (contract: two minutes). */
    private static final Duration DEFAULT_MAX_PREPARATION = Duration.ofSeconds(120);

    /** Default lease of one cleanup run. */
    private static final Duration DEFAULT_CLEANUP_LEASE = Duration.ofMinutes(2);

    /** Default first wait before retrying a failed cleanup. */
    private static final Duration DEFAULT_CLEANUP_INITIAL_BACKOFF = Duration.ofSeconds(15);

    /** Default upper bound of the cleanup backoff. */
    private static final Duration DEFAULT_CLEANUP_MAX_BACKOFF = Duration.ofMinutes(10);

    /** Default cleanups handed to the executor by one sweep. */
    private static final int DEFAULT_CLEANUP_BATCH_SIZE = 5;

    /** Smallest accepted cleanup batch size. */
    private static final int MIN_CLEANUP_BATCH_SIZE = 1;

    /** Smallest accepted number of core threads: below it nothing would ever provision. */
    private static final int MIN_CORE_THREADS = 1;

    /**
     * Longest time {@code POST /attempts} waits, without holding a transaction,
     * for the row to become READY or FAILED before it answers 503
     * {@code workspace-provisioning}. It must stay below the 20 s read timeout of
     * the engine caller; startup fails otherwise.
     */
    private Duration syncWait = DEFAULT_SYNC_WAIT;

    /**
     * Pause between two reads of the row while {@code POST /attempts} waits.
     */
    private Duration syncPollInterval = DEFAULT_SYNC_POLL_INTERVAL;

    /**
     * Seconds sent in {@code Retry-After} when {@code POST /attempts} timed out
     * while the workspace is still being prepared.
     */
    private int retryAfterSeconds = DEFAULT_RETRY_AFTER_SECONDS;

    /**
     * Technical limit of the repository preparation, measured from the creation of
     * the attempt. It stops applying as soon as the row becomes READY, so waiting
     * for the desktop is bounded by the absolute deadline and the existing session
     * credential TTL instead.
     */
    private Duration maxPreparation = DEFAULT_MAX_PREPARATION;

    /**
     * Lease of one cleanup run, so two instances never delete the same repository.
     */
    private Duration cleanupLease = DEFAULT_CLEANUP_LEASE;

    /**
     * First wait before retrying a provider cleanup failure; it doubles with every
     * further attempt and is capped by {@link #cleanupMaxBackoff}.
     */
    private Duration cleanupInitialBackoff = DEFAULT_CLEANUP_INITIAL_BACKOFF;

    /**
     * Upper bound of the cleanup retry backoff.
     */
    private Duration cleanupMaxBackoff = DEFAULT_CLEANUP_MAX_BACKOFF;

    /**
     * Cleanups one sweep hands to the executor.
     */
    private int cleanupBatchSize = DEFAULT_CLEANUP_BATCH_SIZE;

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
     * Lease a running attempt takes on a row. The running attempt renews it at
     * every step, so it must outlast the longest single step, not the whole
     * provisioning; an interrupted attempt is only recovered once it expires.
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
     * Rejects a wait the engine caller could not survive and an executor sizing that cannot run.
     * @throws IllegalStateException when the wait is not positive or is not below the caller read timeout,
     *         or when the executor has no core thread, fewer maximum than core threads or a negative queue
     */
    @Override
    public void afterPropertiesSet() {
        if (syncWait == null || syncWait.isZero() || syncWait.isNegative()
                || syncWait.compareTo(CALLER_READ_TIMEOUT) >= 0) {
            throw new IllegalStateException("app.attempts.provisioning.sync-wait must be positive and below "
                    + CALLER_READ_TIMEOUT + ", got " + syncWait);
        }
        if (syncPollInterval == null || syncPollInterval.isZero() || syncPollInterval.isNegative()) {
            throw new IllegalStateException("app.attempts.provisioning.sync-poll-interval must be positive");
        }
        if (maxPreparation == null || maxPreparation.isZero() || maxPreparation.isNegative()) {
            throw new IllegalStateException("app.attempts.provisioning.max-preparation must be positive");
        }
        if (cleanupLease == null || cleanupLease.isZero() || cleanupLease.isNegative()) {
            throw new IllegalStateException("app.attempts.provisioning.cleanup-lease must be positive");
        }
        if (cleanupInitialBackoff == null || cleanupInitialBackoff.isZero() || cleanupInitialBackoff.isNegative()
                || cleanupMaxBackoff == null || cleanupMaxBackoff.compareTo(cleanupInitialBackoff) < 0) {
            throw new IllegalStateException("app.attempts.provisioning cleanup backoff is invalid");
        }
        if (cleanupBatchSize < MIN_CLEANUP_BATCH_SIZE) {
            throw new IllegalStateException("app.attempts.provisioning.cleanup-batch-size must be at least 1");
        }
        if (coreThreads < MIN_CORE_THREADS) {
            throw new IllegalStateException("app.attempts.provisioning.core-threads must be at least "
                    + MIN_CORE_THREADS + ", got " + coreThreads);
        }
        if (maxThreads < coreThreads) {
            throw new IllegalStateException("app.attempts.provisioning.max-threads must not be below core-threads ("
                    + coreThreads + "), got " + maxThreads);
        }
        if (queueCapacity < 0) {
            throw new IllegalStateException("app.attempts.provisioning.queue-capacity must not be negative, got "
                    + queueCapacity);
        }
    }
}
