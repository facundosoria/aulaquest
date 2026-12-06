package com.utn.socialnotifications.chat.outbox;

import com.utn.socialnotifications.chat.model.ChatOutboxEvent;
import com.utn.socialnotifications.chat.repository.ChatOutboxEventRepository;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Publishes the chat outbox rows claimed for this tick. */
@Component
@Profile("kafka")
@SuppressWarnings("PMD.CommentSize")
public final class ChatOutboxRelay {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChatOutboxRelay.class);

    /** Claims the rows this tick owns. */
    private final ChatOutboxClaimer claimer;

    /** Persists the published or failed outcome of each row. */
    private final ChatOutboxEventRepository repository;

    /** Kafka producer. */
    private final KafkaTemplate<String, String> kafkaTemplate;

    /** Max attempts per row. */
    private final int maxAttempts;

    /** Exponential backoff base. */
    private final long backoffBaseMs;

    /** Bounded wait for the broker acknowledgement. */
    private final long sendTimeoutMs;

    /** Maximum shift used to avoid long overflow. */
    private static final int MAX_BACKOFF_SHIFT = 30;

    /**
     * Creates the relay.
     *
     * @param outboxClaimer leases the rows this replica may publish.
     * @param outboxRepository persists each row's outcome.
     * @param template Kafka template.
     * @param attempts maximum attempts.
     * @param baseMs retry backoff base in milliseconds.
     * @param timeoutMs broker acknowledgement timeout in milliseconds.
     */
    public ChatOutboxRelay(final ChatOutboxClaimer outboxClaimer,
                           final ChatOutboxEventRepository outboxRepository,
                           final KafkaTemplate<String, String> template,
                           @Value("${app.chat.outbox.max-attempts:10}") final int attempts,
                           @Value("${app.chat.outbox.backoff-base-ms:3000}") final long baseMs,
                           @Value("${app.chat.outbox.send-timeout-ms:5000}") final long timeoutMs) {
        this.claimer = Objects.requireNonNull(outboxClaimer, "outboxClaimer must not be null");
        this.repository = Objects.requireNonNull(outboxRepository, "outboxRepository must not be null");
        this.kafkaTemplate = Objects.requireNonNull(template, "template must not be null");
        this.maxAttempts = Math.max(1, attempts);
        this.backoffBaseMs = Math.max(1L, baseMs);
        this.sendTimeoutMs = Math.max(1L, timeoutMs);
    }

    /** Claims the rows due for this tick, then publishes each one outside the claim transaction. */
    @Scheduled(fixedDelayString = "${app.chat.outbox.poll-interval-ms:3000}")
    public void publishDue() {
        for (ChatOutboxEvent event : claimer.claimDue()) {
            publishOne(event);
        }
    }

    private void publishOne(final ChatOutboxEvent event) {
        boolean interrupted = false;
        try {
            kafkaTemplate.send(record(event)).get(sendTimeoutMs, TimeUnit.MILLISECONDS);
            event.markPublished(Instant.now());
        } catch (InterruptedException ex) {
            registerFailure(event, ex);
            interrupted = true;
        } catch (TimeoutException | ExecutionException | RuntimeException ex) {
            registerFailure(event, ex);
        } finally {
            repository.save(event);
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void registerFailure(final ChatOutboxEvent event, final Exception exception) {
        final int nextAttempt = event.getAttempts() + 1;
        final boolean exhausted = nextAttempt >= maxAttempts;
        event.recordFailure(errorMessage(exception), nextAttemptAt(nextAttempt), exhausted);
        LOGGER.warn("Chat outbox publish failed for {} {} attempt {}",
                event.getEventType(), event.getEventId(), event.getAttempts(), exception);
    }

    private Instant nextAttemptAt(final int attempt) {
        final long multiplier = 1L << Math.min(Math.max(0, attempt - 1), MAX_BACKOFF_SHIFT);
        return Instant.now().plusMillis(backoffBaseMs * multiplier);
    }

    private static ProducerRecord<String, String> record(final ChatOutboxEvent event) {
        final ProducerRecord<String, String> record = new ProducerRecord<>(
                event.getDestinationTopic(), event.getAggregateId().toString(), event.getPayload());
        header(record, "eventId", event.getEventId().toString());
        header(record, "eventType", event.getEventType());
        header(record, "X-Request-Id", event.getEventId().toString());
        final String traceparent = MDC.get("traceparent");
        header(record, "traceparent", traceparent != null && !traceparent.isBlank() ? traceparent
                : "00-" + UUID.randomUUID().toString().replace("-", "") + "-0000000000000001-01");
        return record;
    }

    private static void header(final ProducerRecord<String, String> record, final String name, final String value) {
        record.headers().add(name, value.getBytes(StandardCharsets.UTF_8));
    }

    private static String errorMessage(final Exception exception) {
        final Throwable cause = exception.getCause() == null ? exception : exception.getCause();
        final String message = cause.getMessage();
        return message == null || message.isBlank() ? cause.getClass().getSimpleName() : message;
    }
}
