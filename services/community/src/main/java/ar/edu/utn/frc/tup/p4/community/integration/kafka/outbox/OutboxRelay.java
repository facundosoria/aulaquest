package ar.edu.utn.frc.tup.p4.community.integration.kafka.outbox;

import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Relay that publishes pending outbox events to Kafka and stamps them as published.
 */
@SuppressWarnings("PMD.CommentSize")
@Component
@EnableScheduling
@ConditionalOnProperty(name = "app.outbox.relay.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRelay {

    /** Logger of the relay. */
    private static final Logger LOG = LoggerFactory.getLogger(OutboxRelay.class);

    /** Default maximum wait time in seconds for Kafka publish confirmation. */
    private static final int DEFAULT_SEND_TIMEOUT_SECONDS = 5;

    /** Header repeating {@code event_id}. */
    static final String HEADER_EVENT_ID = "eventId";

    /** Header repeating {@code event_type}. */
    static final String HEADER_EVENT_TYPE = "eventType";

    /** Header with the owning organization. */
    static final String HEADER_ORGANIZATION_ID = "organization_id";

    /** Correlation id header. */
    static final String HEADER_REQUEST_ID = "X-Request-Id";

    /** W3C trace context header. */
    static final String HEADER_TRACEPARENT = "traceparent";

    /** The span id takes the last 16 hex digits of the event id. */
    private static final int SPAN_ID_START = 16;

    /** Template used to read and update the outbox table. */
    private final JdbcTemplate jdbcTemplate;

    /** Template used to publish the events. */
    private final KafkaTemplate<String, String> kafkaTemplate;

    /** Maximum number of events published per run. */
    @Value("${app.outbox.relay.batch-size:50}")
    private int batchSize;

    /** Maximum wait time in seconds for Kafka publish confirmation. */
    @Value("${app.outbox.relay.send-timeout-seconds:5}")
    private int sendTimeoutSeconds = DEFAULT_SEND_TIMEOUT_SECONDS;

    /**
     * Constructor with dependency injection.
     *
     * @param pJdbcTemplate template used to read and update the outbox table
     * @param pKafkaTemplate template used to publish the events
     */
    public OutboxRelay(final JdbcTemplate pJdbcTemplate, final KafkaTemplate<String, String> pKafkaTemplate) {
        this.jdbcTemplate = pJdbcTemplate;
        this.kafkaTemplate = pKafkaTemplate;
    }

    /**
     * Publishes the pending outbox events and stamps the confirmed ones as published. Rows are
     * locked with {@code FOR UPDATE SKIP LOCKED} so concurrent relays never publish the same event
     * twice. The whole batch is sent asynchronously and confirmed against ONE overall deadline of
     * {@code send-timeout-seconds}, so a broker that does not answer keeps the transaction (and the
     * row locks and the pooled connection) open for about one timeout, not one per event. Events
     * that were not confirmed in time, or failed, stay pending and are retried by the next run
     * (at-least-once; consumers deduplicate by {@code event_id}). A failure is never stamped, and
     * neither are the later events of the same message key, so a row is never marked published
     * while an earlier one of its key is still pending.
     */
    @Scheduled(fixedDelayString = "${app.outbox.relay.fixed-delay:5000}")
    @Transactional
    public void publishPending() {
        final List<OutboxEvent> events = jdbcTemplate.query(
                "SELECT id, topic, message_key, event_type, payload, organization_id, traceparent, request_id, "
                        + "created_at, published_at "
                        + "FROM outbox_events WHERE published_at IS NULL ORDER BY created_at "
                        + "FOR UPDATE SKIP LOCKED LIMIT ?",
                this::mapRow,
                batchSize);
        if (events.isEmpty()) {
            return;
        }
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(sendTimeoutSeconds);
        final List<InFlight> inFlight = sendUntil(events, deadline);
        for (final OutboxEvent confirmed : confirmedPrefixPerKey(inFlight, deadline)) {
            jdbcTemplate.update(
                    "UPDATE outbox_events SET published_at = now() WHERE id = ?",
                    confirmed.id());
        }
    }

    /**
     * Sends the events without waiting for their confirmation. {@code send()} can itself block
     * (topic metadata, bounded by {@code max.block.ms}), so no new send starts once the deadline
     * has passed: the remaining events stay pending for the next run.
     *
     * @param events claimed events, oldest first
     * @param deadline {@code System.nanoTime()} value after which no send starts
     * @return the events handed to the producer, with their delivery futures
     */
    private List<InFlight> sendUntil(final List<OutboxEvent> events, final long deadline) {
        final List<InFlight> inFlight = new ArrayList<>(events.size());
        for (final OutboxEvent event : events) {
            if (System.nanoTime() - deadline >= 0) {
                LOG.warn("Outbox send deadline reached after {} of {} events; the rest stays pending",
                        inFlight.size(), events.size());
                break;
            }
            inFlight.add(new InFlight(event, kafkaTemplate.send(toRecord(event))));
        }
        return inFlight;
    }

    /**
     * Waits for the sends against the shared deadline and returns the confirmed events. Per key
     * only the confirmed prefix counts: after the first unconfirmed event of a key, its later
     * events are left pending even if Kafka acknowledged them (a duplicate is harmless, a gap is
     * not). Futures that finish after the deadline are ignored.
     *
     * @param inFlight events handed to the producer, in send order
     * @param deadline {@code System.nanoTime()} value up to which confirmations are awaited
     * @return the events to stamp as published
     */
    private List<OutboxEvent> confirmedPrefixPerKey(final List<InFlight> inFlight, final long deadline) {
        final List<OutboxEvent> confirmed = new ArrayList<>(inFlight.size());
        final Set<String> blockedKeys = new HashSet<>();
        for (final InFlight sent : inFlight) {
            final String key = sent.event().messageKey();
            if (blockedKeys.contains(key)) {
                continue;
            }
            if (isConfirmed(sent, deadline)) {
                confirmed.add(sent.event());
            } else {
                blockedKeys.add(key);
            }
        }
        return confirmed;
    }

    private boolean isConfirmed(final InFlight sent, final long deadline) {
        if (sent.future() == null) {
            return true;
        }
        try {
            sent.future().get(Math.max(0L, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
            return true;
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            LOG.error("Interrupted while publishing event id={}", sent.event().id(), e);
        } catch (final ExecutionException | TimeoutException e) {
            LOG.error("Failed to publish outbox event id={} to topic {}: {}",
                    sent.event().id(), sent.event().topic(), e.toString());
        }
        return false;
    }

    /**
     * Builds the Kafka record with the platform headers: {@code eventId} and {@code eventType}
     * repeat the envelope and {@code organization_id} carries the owning organization. The trace
     * context captured when the event was written wins; when the row has none,
     * {@code X-Request-Id} and {@code traceparent} are derived from the event id, so retries carry
     * the same correlation (contratos-kafka v8).
     *
     * @param event pending outbox event
     * @return record ready to send
     */
    static ProducerRecord<String, String> toRecord(final OutboxEvent event) {
        final ProducerRecord<String, String> record =
                new ProducerRecord<>(event.topic(), event.messageKey(), event.payload());
        final String eventId = event.id().toString();
        final String hex = eventId.replace("-", "");
        record.headers()
                .add(HEADER_EVENT_ID, bytes(eventId))
                .add(HEADER_EVENT_TYPE, bytes(event.eventType()));
        if (event.organizationId() != null) {
            record.headers().add(HEADER_ORGANIZATION_ID, bytes(event.organizationId().toString()));
        }
        record.headers()
                .add(HEADER_REQUEST_ID, bytes(event.requestId() != null ? event.requestId() : eventId))
                .add(HEADER_TRACEPARENT, bytes(event.traceparent() != null ? event.traceparent()
                        : "00-" + hex + "-" + hex.substring(SPAN_ID_START) + "-01"));
        return record;
    }

    private static byte[] bytes(final String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    @SuppressWarnings("PMD.UnusedFormalParameter")
    private OutboxEvent mapRow(final ResultSet rs, final int rowNum) throws SQLException {
        return new OutboxEvent(
                rs.getObject("id", UUID.class),
                rs.getString("topic"),
                rs.getString("message_key"),
                rs.getString("event_type"),
                rs.getString("payload"),
                rs.getObject("organization_id", UUID.class),
                rs.getString("traceparent"),
                rs.getString("request_id"),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("published_at", OffsetDateTime.class));
    }

    /**
     * Event already handed to the producer.
     *
     * @param event outbox row
     * @param future delivery confirmation, null when the template returned none
     */
    private record InFlight(OutboxEvent event, CompletableFuture<?> future) {
    }
}
