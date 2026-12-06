package com.utn.socialnotifications.notifications.outbox;

import com.utn.socialnotifications.chat.moderation.model.ModerationOutboxEvent;
import com.utn.socialnotifications.chat.moderation.repository.ModerationOutboxRepository;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.errors.NetworkException;
import org.apache.kafka.common.errors.RetriableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Worker that periodically polls and publishes pending moderation outbox events.
 *
 * <p>Uses {@link ModerationOutboxClaimer} to atomically claim events under lease protection
 * and avoid message duplication in multi-instance deployments.</p>
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "checkstyle:DesignForExtension"})
public class ModerationOutboxWorker {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(
            ModerationOutboxWorker.class);

    /** Largest left shift of the backoff, so the multiplier never overflows a long. */
    private static final int MAX_BACKOFF_SHIFT = 30;

    /** Default retry backoff base in milliseconds. */
    private static final long DEFAULT_BACKOFF_BASE_MS = 3000L;

    /** Default maximum backoff in milliseconds. */
    private static final long DEFAULT_MAX_BACKOFF_MS = 300000L;

    /** Default broker send timeout in milliseconds. */
    private static final long DEFAULT_SEND_TIMEOUT_MS = 5000L;

    /** Default lease duration in milliseconds. */
    private static final long DEFAULT_LEASE_MS = 30000L;

    /** Default producer maximum block time in milliseconds. */
    private static final long DEFAULT_MAX_BLOCK_MS = 2000L;

    /** Claims the rows this tick owns under lease protection. */
    private final ModerationOutboxClaimer claimer;

    /** Repository for querying and updating outbox events. */
    private final ModerationOutboxRepository repository;

    /** Optional Kafka producer template. */
    private final Optional<KafkaTemplate<String, String>> kafkaTemplate;

    /** Target topic for chat domain events. */
    private final String chatEventsTopic;

    /** Maximum allowed attempts before marking event as failed. */
    private final int maxAttempts;

    /** Exponential backoff base in milliseconds. */
    private final long backoffBaseMs;

    /** Longest wait between two attempts of the same row in milliseconds. */
    private final long maxBackoffMs;

    /** Bounded wait for the broker acknowledgement in milliseconds. */
    private final long sendTimeoutMs;

    /** How long a claimed row stays leased to this replica. */
    private final long leaseMs;

    /** Longest one send can take: waiting for the topic metadata, then for acknowledgement. */
    private final long sendBudgetMs;

    /**
     * Constructs the outbox worker with full configuration.
     *
     * @param outboxClaimer leases the rows this replica may publish.
     * @param repo outbox repository.
     * @param template optional Kafka template.
     * @param topic target chat events topic.
     * @param attempts maximum delivery attempts before failure.
     * @param baseMs retry backoff base in milliseconds.
     * @param maxMs longest backoff in milliseconds.
     * @param timeoutMs broker acknowledgement timeout in milliseconds.
     * @param lease how long a claimed row stays leased.
     * @param maxBlockMs how long a send may wait for topic metadata.
     */
    @Autowired
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ModerationOutboxWorker(
            final ModerationOutboxClaimer outboxClaimer,
            final ModerationOutboxRepository repo,
            final Optional<KafkaTemplate<String, String>> template,
            @Value("${app.kafka.topics.chat-events:chat.events}")
            final String topic,
            @Value("${app.chat.moderation.outbox.max-attempts:5}")
            final int attempts,
            @Value("${app.chat.moderation.outbox.backoff-base-ms:3000}")
            final long baseMs,
            @Value("${app.chat.moderation.outbox.max-backoff-ms:300000}")
            final long maxMs,
            @Value("${app.chat.moderation.outbox.send-timeout-ms:5000}")
            final long timeoutMs,
            @Value("${app.chat.moderation.outbox.lease-ms:30000}")
            final long lease,
            @Value("${app.kafka.producer.max-block-ms:2000}")
            final long maxBlockMs) {
        this.claimer = Objects.requireNonNull(outboxClaimer, "outboxClaimer must not be null");
        this.repository = Objects.requireNonNull(repo, "repo must not be null");
        this.kafkaTemplate = Objects.requireNonNull(template, "template must not be null");
        this.chatEventsTopic = Objects.requireNonNull(topic, "topic must not be null");
        this.maxAttempts = Math.max(1, attempts);
        this.backoffBaseMs = Math.max(1L, baseMs);
        this.maxBackoffMs = Math.max(this.backoffBaseMs, maxMs);
        this.sendTimeoutMs = Math.max(1L, timeoutMs);
        this.leaseMs = Math.max(1L, lease);
        this.sendBudgetMs = this.sendTimeoutMs + Math.max(0L, maxBlockMs);
        if (this.leaseMs <= this.sendBudgetMs) {
            throw new IllegalArgumentException("app.chat.moderation.outbox.lease-ms (" + this.leaseMs
                    + ") must be longer than the worst case of one send (" + this.sendBudgetMs
                    + " ms: send-timeout-ms plus the producer's max-block-ms)");
        }
    }

    /**
     * Convenience constructor for tests with default timeouts and backoffs.
     *
     * @param outboxClaimer claimer instance.
     * @param repo repository instance.
     * @param template optional Kafka template.
     * @param topic target chat events topic.
     * @param attempts maximum delivery attempts before failure.
     */
    public ModerationOutboxWorker(
            final ModerationOutboxClaimer outboxClaimer,
            final ModerationOutboxRepository repo,
            final Optional<KafkaTemplate<String, String>> template,
            final String topic,
            final int attempts) {
        this(outboxClaimer, repo, template, topic, attempts,
                DEFAULT_BACKOFF_BASE_MS, DEFAULT_MAX_BACKOFF_MS,
                DEFAULT_SEND_TIMEOUT_MS, DEFAULT_LEASE_MS, DEFAULT_MAX_BLOCK_MS);
    }

    /**
     * Polls claimed outbox records and sends them to Kafka.
     */
    @Scheduled(fixedDelayString = "${app.chat.moderation.outbox.poll-ms:3000}")
    public void publishPendingEvents() {
        if (kafkaTemplate.isEmpty()) {
            return;
        }

        final long leaseEnd = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(leaseMs);
        for (final ModerationOutboxEvent event : claimer.claimDue()) {
            if (System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(sendBudgetMs) > leaseEnd) {
                LOGGER.debug("Moderation outbox tick ends with rows left: lease cannot cover another send");
                return;
            }
            if (!publishOne(event)) {
                return;
            }
        }
    }

    private boolean publishOne(final ModerationOutboxEvent event) {
        final ProducerRecord<String, String> record = createRecord(event);
        boolean brokerReachable = true;

        try {
            kafkaTemplate.get().send(record).get(sendTimeoutMs, TimeUnit.MILLISECONDS);
            event.markProcessed(OffsetDateTime.now());
            LOGGER.debug("Published outbox event {}", event.getEventId());
        } catch (final InterruptedException ex) {
            Thread.currentThread().interrupt();
            LOGGER.warn("Interrupted while publishing outbox event {}", event.getEventId());
            brokerReachable = false;
            registerFailure(event, ex, true);
        } catch (final TimeoutException | ExecutionException | RuntimeException ex) {
            final boolean transientFailure = isTransient(ex);
            brokerReachable = !transientFailure;
            LOGGER.warn("Failed to publish outbox event {}: {}", event.getEventId(), ex.getMessage());
            registerFailure(event, ex, transientFailure);
        }

        repository.save(event);
        return brokerReachable;
    }

    private void registerFailure(
            final ModerationOutboxEvent event,
            final Exception exception,
            final boolean transientFailure) {
        final int nextAttempt = event.getRetryCount() + 1;
        final boolean exhausted = !transientFailure && nextAttempt >= maxAttempts;
        event.recordFailure(errorMessage(exception), nextAttemptAt(nextAttempt), exhausted);
        LOGGER.warn("Moderation outbox publish failed for {} {} attempt {} ({})",
                event.getEventType(), event.getEventId(), event.getRetryCount(),
                exhausted ? "given up" : "will retry", exception);
    }

    private Instant nextAttemptAt(final int attempt) {
        final long multiplier = 1L << Math.min(Math.max(0, attempt - 1), MAX_BACKOFF_SHIFT);
        return Instant.now().plusMillis(Math.min(maxBackoffMs, backoffBaseMs * multiplier));
    }

    /**
     * Determines whether the failure is transient (e.g. broker outage, network drop, timeout)
     * rather than a permanent failure of the row itself.
     *
     * @param exception what stopped the send.
     * @return true for timeouts, network drops, or any exception Kafka considers retriable.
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
        Throwable current = exception;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        final String message = current.getMessage();
        return message != null && !message.isBlank() ? message : current.getClass().getSimpleName();
    }

    private ProducerRecord<String, String> createRecord(final ModerationOutboxEvent event) {
        final ProducerRecord<String, String> record =
                new ProducerRecord<>(chatEventsTopic, event.getAggregateId(), event.getPayload());

        final String requestId = resolveRequestId(event);
        record.headers().add("X-Request-Id", requestId.getBytes(StandardCharsets.UTF_8));

        final String traceparent = resolveTraceparent();
        record.headers().add("traceparent", traceparent.getBytes(StandardCharsets.UTF_8));

        return record;
    }

    private String resolveRequestId(final ModerationOutboxEvent event) {
        final String mdcId = getFirstNonBlankMdc("requestId", "request_id");
        if (mdcId != null) {
            return mdcId;
        }
        return event.getEventId() != null
                ? event.getEventId().toString()
                : UUID.randomUUID().toString();
    }

    private String resolveTraceparent() {
        final String direct = MDC.get("traceparent");
        if (direct != null && !direct.isBlank()) {
            return direct;
        }
        final String traceId = MDC.get("traceId");
        if (traceId != null && !traceId.isBlank()) {
            final String spanId = MDC.get("span_id");
            final String effectiveSpanId = (spanId != null && !spanId.isBlank())
                    ? spanId : "0000000000000001";
            return "00-" + traceId + "-" + effectiveSpanId + "-01";
        }
        final String fallbackTraceId = UUID.randomUUID().toString().replace("-", "");
        return "00-" + fallbackTraceId + "-0000000000000001-01";
    }

    private String getFirstNonBlankMdc(final String... keys) {
        for (final String key : keys) {
            final String val = MDC.get(key);
            if (val != null && !val.isBlank()) {
                return val;
            }
        }
        return null;
    }
}
