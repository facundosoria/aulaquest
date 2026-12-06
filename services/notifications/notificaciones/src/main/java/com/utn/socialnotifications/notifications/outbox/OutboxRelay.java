package com.utn.socialnotifications.notifications.outbox;

import com.utn.socialnotifications.notifications.model.OutboxEvent;
import com.utn.socialnotifications.notifications.repository.OutboxEventRepository;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.kafka.common.errors.NetworkException;
import org.apache.kafka.common.errors.RetriableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Publishes the outbox rows claimed for this tick.
 *
 * <p>A failure of the broker itself (it is down, slow or has no leader yet) never exhausts a row:
 * the row waits for its next attempt with a capped exponential backoff and goes out when the broker
 * is back, however long that takes. Only a failure that retrying cannot fix, such as a payload the
 * broker refuses, counts against the attempt budget and ends in {@code FAILED}.</p>
 */
@Component
@Profile("kafka")
@SuppressWarnings("PMD.CommentSize")
public class OutboxRelay {

    /** Relay logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(OutboxRelay.class);

    /** Largest left shift of the backoff, so the multiplier never overflows a long. */
    private static final int MAX_BACKOFF_SHIFT = 30;

    /** Claims the rows this tick owns. */
    private final OutboxClaimer claimer;

    /** Persists the published or failed outcome of each row. */
    private final OutboxEventRepository repository;

    /** Kafka producer. */
    private final KafkaTemplate<String, String> kafkaTemplate;

    /** Attempts a permanent failure may take before the row is marked failed. */
    private final int maxAttempts;

    /** Exponential backoff base. */
    private final long backoffBaseMs;

    /** Longest wait between two attempts of the same row. */
    private final long maxBackoffMs;

    /** Bounded wait for the broker acknowledgement. */
    private final long sendTimeoutMs;

    /** How long a claimed row stays leased to this replica. */
    private final long leaseMs;

    /** Longest one send can take: waiting for the topic metadata, then for the acknowledgement. */
    private final long sendBudgetMs;

    /**
     * Creates the relay.
     *
     * @param outboxClaimer leases the rows this replica may publish.
     * @param outboxRepository persists each row's outcome.
     * @param template Kafka producer.
     * @param attempts attempts a permanent failure may take.
     * @param baseMs retry backoff base in milliseconds.
     * @param maxMs longest backoff in milliseconds.
     * @param timeoutMs broker acknowledgement timeout in milliseconds.
     * @param lease how long a claimed row stays leased, the same value the claimer uses.
     * @param maxBlockMs how long a send may wait for the topic metadata, as the producer is set up.
     * @throws IllegalArgumentException when the lease does not cover even one send, because the
     *     relay would then never publish anything.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public OutboxRelay(final OutboxClaimer outboxClaimer,
                       final OutboxEventRepository outboxRepository,
                       final KafkaTemplate<String, String> template,
                       @Value("${app.outbox.max-attempts:5}") final int attempts,
                       @Value("${app.outbox.backoff-base-ms:3000}") final long baseMs,
                       @Value("${app.outbox.max-backoff-ms:300000}") final long maxMs,
                       @Value("${app.outbox.send-timeout-ms:5000}") final long timeoutMs,
                       @Value("${app.outbox.lease-ms:30000}") final long lease,
                       @Value("${app.kafka.producer.max-block-ms:2000}") final long maxBlockMs) {
        this.claimer = Objects.requireNonNull(outboxClaimer, "outboxClaimer must not be null");
        this.repository = Objects.requireNonNull(outboxRepository, "outboxRepository must not be null");
        this.kafkaTemplate = Objects.requireNonNull(template, "template must not be null");
        this.maxAttempts = Math.max(1, attempts);
        this.backoffBaseMs = Math.max(1L, baseMs);
        this.maxBackoffMs = Math.max(this.backoffBaseMs, maxMs);
        this.sendTimeoutMs = Math.max(1L, timeoutMs);
        this.leaseMs = Math.max(1L, lease);
        this.sendBudgetMs = this.sendTimeoutMs + Math.max(0L, maxBlockMs);
        if (this.leaseMs <= this.sendBudgetMs) {
            throw new IllegalArgumentException("app.outbox.lease-ms (" + this.leaseMs + ") must be longer than the"
                    + " worst case of one send (" + this.sendBudgetMs + " ms: send-timeout-ms plus the producer's"
                    + " max-block-ms), or the relay could never publish a row inside its lease");
        }
    }

    /**
     * Claims the rows due for this tick, then publishes each one outside the claim transaction.
     *
     * <p>The tick stops at the first failure of the broker: the rest of the batch would wait the
     * whole acknowledgement timeout one after another, and their lease would run out meanwhile. It
     * also stops when the lease left cannot cover one more send, so no row is published after another
     * replica was allowed to claim it. Rows it did not reach keep their lease and are tried again
     * when it runs out.</p>
     */
    @Scheduled(fixedDelayString = "${app.outbox.poll-interval-ms:3000}")
    public void publishPending() {
        // The lease starts when the rows are claimed, so the clock starts before the claim.
        final long leaseEnd = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(leaseMs);
        for (OutboxEvent event : claimer.claimDue()) {
            if (System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(sendBudgetMs) > leaseEnd) {
                LOGGER.debug("Outbox tick ends with rows left: the lease cannot cover another send");
                return;
            }
            if (!publishOne(event)) {
                return;
            }
        }
    }

    /**
     * Publishes one row and stores the outcome.
     *
     * @param event claimed row.
     * @return false when the broker could not be reached, so the tick should stop.
     */
    private boolean publishOne(final OutboxEvent event) {
        boolean brokerReachable = true;
        try {
            kafkaTemplate.send(event.getDestinationTopic(), messageKey(event), event.getPayload())
                    .get(sendTimeoutMs, TimeUnit.MILLISECONDS);
            event.markPublished(Instant.now());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            brokerReachable = false;
            registerFailure(event, exception, true);
        } catch (TimeoutException | ExecutionException | RuntimeException exception) {
            final boolean transientFailure = isTransient(exception);
            brokerReachable = !transientFailure;
            registerFailure(event, exception, transientFailure);
        }
        repository.save(event);
        return brokerReachable;
    }

    private void registerFailure(final OutboxEvent event, final Exception exception, final boolean transientFailure) {
        final int nextAttempt = event.getAttempts() + 1;
        final boolean exhausted = !transientFailure && nextAttempt >= maxAttempts;
        event.recordFailure(errorMessage(exception), nextAttemptAt(nextAttempt), exhausted);
        LOGGER.warn("Outbox publish failed for {} {} attempt {} ({})", event.getEventType(), event.getEventId(),
                event.getAttempts(), exhausted ? "given up" : "will retry", exception);
    }

    private Instant nextAttemptAt(final int attempt) {
        final long multiplier = 1L << Math.min(Math.max(0, attempt - 1), MAX_BACKOFF_SHIFT);
        return Instant.now().plusMillis(Math.min(maxBackoffMs, backoffBaseMs * multiplier));
    }

    /**
     * Whether the failure is the broker's condition, not the row's: waiting is the right answer.
     *
     * @param exception what stopped the send.
     * @return true for a timeout or any failure Kafka itself marks as retriable.
     */
    private static boolean isTransient(final Exception exception) {
        Throwable current = exception;
        while (current != null) {
            if (current instanceof TimeoutException
                    || current instanceof org.apache.kafka.common.errors.TimeoutException
                    || current instanceof NetworkException
                    || current instanceof RetriableException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static String errorMessage(final Exception exception) {
        final Throwable cause = exception.getCause() == null ? exception : exception.getCause();
        final String message = cause.getMessage();
        return message == null || message.isBlank() ? cause.getClass().getSimpleName() : message;
    }

    private static String messageKey(final OutboxEvent event) {
        if (event.getMessageKey() == null || event.getMessageKey().isBlank()) {
            return event.getAggregateId().toString();
        }
        return event.getMessageKey();
    }
}
