package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.services.OutboxRelayClusterLock;
import ar.edu.utn.frc.tup.p4.services.OutboxRelayService;
import ar.edu.utn.frc.tup.p4.services.OutboxRelayTrigger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Service;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Serialized, coalescing runner of the outbox relay (GitHub #358 / Task #14241,
 * design KD2, KD8). Every relay run of the instance, scheduled tick or
 * after-commit wake, executes {@link OutboxRelayService#relayPendingEvents()}
 * on the single thread of {@code outboxRelayExecutor}, so two runs never
 * overlap and the per-key order the relay keeps within a run holds across runs.
 *
 * <p>The {@code pending} flag is set when a run is requested and cleared right
 * before the run reads the table. A row committed before the flag is cleared is
 * seen by that run; a row committed after it submits exactly one more run,
 * which the single thread starts only when the current one ends. No wake is
 * lost and a burst of commits costs at most one queued run.</p>
 *
 * <p>Across instances, each run first takes the {@link OutboxRelayClusterLock}
 * (Task #14249): a PostgreSQL advisory lock, or a pass-through on other
 * databases. When another instance holds it, the run waits
 * {@code lock-retry-delay-ms} and tries again, up to {@code lock-max-retries}
 * more times, then gives up: the holder is relaying every pending row, and a
 * row it missed goes out on a later run or tick.</p>
 */
@Service
@ConditionalOnProperty(name = "market.messaging.transport", havingValue = "kafka")
public class CoalescingOutboxRelayRunner implements OutboxRelayTrigger {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(CoalescingOutboxRelayRunner.class);

    /**
     * Service performing the actual relay delivery.
     */
    private final OutboxRelayService relayService;

    /**
     * Single-thread executor every run is submitted to.
     */
    private final TaskExecutor executor;

    /**
     * Whether a run is queued and has not started reading the table yet.
     */
    private final AtomicBoolean pending = new AtomicBoolean();

    /**
     * Lock every run takes so only one runs across instances.
     */
    private final OutboxRelayClusterLock clusterLock;

    /**
     * Wait between two tries of the lock, in milliseconds.
     */
    private final long lockRetryDelayMs;

    /**
     * Further tries of the lock after the first miss.
     */
    private final int lockMaxRetries;

    /**
     * Builds the runner with its relay service, its dedicated executor and the
     * cluster lock.
     *
     * @param service service performing the relay delivery
     * @param outboxRelayExecutor single-thread executor of the relay runs
     * @param lock lock every run takes across instances
     * @param properties messaging properties carrying the lock retries
     */
    public CoalescingOutboxRelayRunner(OutboxRelayService service,
            @Qualifier("outboxRelayExecutor") TaskExecutor outboxRelayExecutor,
            OutboxRelayClusterLock lock, MessagingProperties properties) {
        this.relayService = service;
        this.executor = outboxRelayExecutor;
        this.clusterLock = lock;
        this.lockRetryDelayMs = properties.getRelay().getLockRetryDelayMs();
        this.lockMaxRetries = properties.getRelay().getLockMaxRetries();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void requestRun() {
        if (!pending.compareAndSet(false, true)) {
            return;
        }
        try {
            executor.execute(this::runOnce);
        } catch (TaskRejectedException ex) {
            pending.set(false);
            LOGGER.debug("Outbox relay run not submitted, executor is shutting down: {}", ex.getMessage());
        }
    }

    /**
     * Runs the relay once under the cluster lock. Clears {@code pending}
     * before reading the table, retries a bounded number of times while
     * another instance holds the lock, and swallows any
     * {@link RuntimeException} (for example a database failure): the next
     * request or tick is the retry.
     */
    private void runOnce() {
        pending.set(false);
        for (int attempt = 0; attempt <= lockMaxRetries; attempt++) {
            try {
                if (clusterLock.runExclusively(relayService::relayPendingEvents)) {
                    return;
                }
            } catch (RuntimeException ex) {
                LOGGER.warn("Outbox relay run failed: {}", ex.getMessage(), ex);
                return;
            }
            if (attempt < lockMaxRetries && !pause()) {
                return;
            }
        }
        LOGGER.debug("Outbox relay lock held by another instance after {} tries; leaving the rows to it",
                lockMaxRetries + 1);
    }

    /**
     * Waits {@code lockRetryDelayMs} before the next try of the lock.
     *
     * @return {@code false} when the thread was interrupted, which ends the run
     */
    private boolean pause() {
        try {
            Thread.sleep(lockRetryDelayMs);
            return true;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
